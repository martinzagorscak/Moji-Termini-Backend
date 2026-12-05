# M14: Otkazivanje termina + optimistic locking (R-05, R-06)

## Teorija

### Pravila iz speca

| ID | Pravilo |
|---|---|
| **R-05** | Otkazati se može samo `BOOKED` termin sa `startsAt > now`. `CANCELLED` i `DONE` su konačni. Inače `APPOINTMENT_NOT_CANCELLABLE`. |
| **R-06** | Otkazivanje oslobađa slot: opet se nudi svima. |

Odgovori za `POST /api/v1/me/appointments/{id}/cancel`:

| Status | Kada |
|---|---|
| `200 OK` | otkazano; tijelo je termin sa `status: "cancelled"` |
| `200 OK` | termin je **već otkazan**: vrati trenutno stanje (idempotentno, sigurno za ponoviti) |
| `404 APPOINTMENT_NOT_FOUND` | nepostojeći ili tuđi termin (R-09) |
| `409 APPOINTMENT_NOT_CANCELLABLE` | `DONE`, ili `BOOKED` koji je već počeo |

### Akcija, a ne `DELETE`

Spec: *"Cancel is an action, not a delete: the appointment stays in the history as `cancelled`."*

- `DELETE /appointments/5` bi značio "ovaj resurs više ne postoji". Ali otkazani termin **postoji**: pacijent ga vidi
  u povijesti, s datumom otkazivanja.
- `POST /appointments/5/cancel` je **akcija** nad resursom koja mijenja njegovo stanje. Isti obrazac se koristi za
  "pošalji", "odobri", "arhiviraj"...

### Idempotentnost

Operacija je **idempotentna** kad ponavljanje daje isti rezultat kao prvo izvršavanje. Mobilna aplikacija može
poslati otkazivanje, izgubiti mrežu prije odgovora i poslati ga ponovno. Bez idempotentnosti bi drugi pokušaj dobio
grešku "termin se ne može otkazati" za termin koji je upravo uspješno otkazala, a korisnik bi vidio grešku za nešto
što je uspjelo.

Zato `CANCELLED` termin na ponovni `cancel` vraća **200** s trenutnim stanjem, bez promjena u bazi.

### Pravilo koje vraća odluku

Kao u M13, pravilo vraća **odluku s razlogom**, ne `Boolean`:

```kotlin
enum class CancelDecision { CANCEL, ALREADY_CANCELLED, NOT_CANCELLABLE }

fun checkCancel(status: AppointmentStatus, startsAt: Instant): CancelDecision = when {
    status == AppointmentStatus.CANCELLED -> CancelDecision.ALREADY_CANCELLED
    isCancellable(status, startsAt) -> CancelDecision.CANCEL
    else -> CancelDecision.NOT_CANCELLABLE
}
```

Servis po odluci: otkaže, vrati trenutno stanje ili baci exception. `isCancellable` iz M10 se ponovno koristi, pa je
pravilo za polje `cancellable` u odgovoru i za samo otkazivanje **isto**.

### Dirty checking u praksi

```kotlin
appointment.status = AppointmentStatus.CANCELLED
appointment.cancelledAt = rules.now()
// nema save(): termin je učitan u ovoj transakciji, pa Hibernate sam napravi UPDATE (M7)
```

### Problem: dvije promjene istog termina u isto vrijeme

U M15 dolazi job koji termine čije je vrijeme prošlo prebacuje iz `BOOKED` u `DONE`. Zamisli da se pacijent i job
"sretnu" na istom terminu:

```
Pacijent: učita termin (BOOKED, version 0) ── provjeri: može ──────────────→ UPDATE status = CANCELLED
Job:              učita termin (BOOKED, version 0) ── UPDATE status = DONE
```

Oba su pročitala `BOOKED` i oba misle da smiju. Bez zaštite **zadnji pobjeđuje**: termin bi mogao završiti kao
`CANCELLED` iako je već odrađen, ili obrnuto. To je **lost update**: jedna promjena tiho pregazi drugu.

### Optimistic locking (`@Version`)

Entitet `Appointment` od M10 ima:
```kotlin
@Version
var version: Long = 0
```

Hibernate tada svaki `UPDATE` napravi ovako:
```sql
UPDATE appointment
SET status = 'CANCELLED', cancelled_at = ?, version = 1
WHERE id = 5 AND version = 0          -- ← samo ako nitko nije mijenjao od mog čitanja
```

- Ako je verzija još 0, update prođe i verzija postane 1.
- Ako ju je netko u međuvremenu promijenio (job je postavio `DONE` i verziju 1), `WHERE ... AND version = 0` ne
  pronađe nijedan redak. Hibernate vidi "0 redaka promijenjeno" i baci exception. Spring ga pretvori u
  `ObjectOptimisticLockingFailureException`.

**Optimistic** jer se ništa ne zaključava unaprijed: pretpostavlja se da su sukobi rijetki, a provjera se radi tek
pri zapisu. Alternativa je **pessimistic** locking (`SELECT ... FOR UPDATE`), koji zaključa redak pri čitanju, pa svi
ostali čekaju. To je sigurno, ali sporije i sklono deadlockovima. Za rijedak sukob (otkazivanje točno kad job radi)
optimistic je pravi izbor.

### Prevođenje sukoba

Spec: *"translate `OptimisticLockingFailureException` into a retry or `409`."*

Kao kod rezervacije (M13), greška dolazi iz baze, pa `UPDATE` treba izvršiti unutar `try`:

```kotlin
try {
    appointmentRepository.flush()                     // UPDATE ... WHERE version = ? SADA
} catch (ex: OptimisticLockingFailureException) {
    throw AppointmentNotCancellableException(id)      // netko je u međuvremenu promijenio termin → 409
}
```

Biramo **409**: stanje se promijenilo između čitanja i zapisa, pa otkazivanje više nije sigurno. Klijent može
osvježiti termin i vidjeti novo stanje. Retry bi bio drugi valjan izbor, ali traži novu transakciju i više koda. Ovaj
izbor vrijedi obrazložiti u `SOLUTION.md`.

## Zadatak

1. **`appointment/CancelDecision.kt`:** enum s tri odluke.
2. **`AppointmentRules.checkCancel(status, startsAt): CancelDecision`** iz teorije.
3. **`exception/AppointmentNotCancellableException(id)`** → `APPOINTMENT_NOT_CANCELLABLE`.
4. **`AppointmentService.cancel(patientId, id): AppointmentResponse`**, s `@Transactional` (bez `readOnly`):
   1. `findByIdAndPatientId(id, patientId)` ili `AppointmentNotFoundException` (R-09);
   2. `when (rules.checkCancel(...))`:
      - `ALREADY_CANCELLED` → vrati `toResponse()` bez promjena;
      - `NOT_CANCELLABLE` → baci `AppointmentNotCancellableException`;
      - `CANCEL` → `status = CANCELLED`, `cancelledAt = rules.now()`, pa `appointmentRepository.flush()` u `try` s
        prevođenjem `OptimisticLockingFailureException` (iz `org.springframework.dao`);
   3. vrati `toResponse()`.
5. **`AppointmentController`:** `@PostMapping("/{id}/cancel")` vraća `AppointmentResponse` (uvijek 200).
6. **Testovi:**
   - `AppointmentRulesTest`: `checkCancel` za budući `BOOKED` (`CANCEL`), `CANCELLED` (`ALREADY_CANCELLED`), `DONE`
     (`NOT_CANCELLABLE`), počeli `BOOKED` (`NOT_CANCELLABLE`) i `BOOKED` koji počinje **točno sada**
     (`NOT_CANCELLABLE`);
   - `AppointmentControllerTest`: uspjeh 200; `AppointmentNotFoundException` → 404;
     `AppointmentNotCancellableException` → `409 APPOINTMENT_NOT_CANCELLABLE`.
7. **Provjera** (`http/cancel.http`, na svježoj bazi):
   - otkaži Ivanin budući `BOOKED` termin → 200, `status: "cancelled"`, `cancelledAt` postavljen, `cancellable: false`;
   - isti zahtjev ponovno → 200, isti odgovor (idempotentno);
   - slot otkazanog termina se opet pojavi u `/doctors/{id}/slots` (R-06);
   - otkaži `DONE` termin → 409;
   - otkaži prošli `BOOKED` termin → 409;
   - otkaži Markov termin → 404;
   - u SQL logu pronađi `UPDATE appointment ... where id=? and version=?`.

Test u kojem se otkazivanje stvarno "sudari" s drugom promjenom dolazi u M16, protiv prave baze.

## Pitanja i odgovori

**1. Zašto `POST /appointments/{id}/cancel`, a ne `DELETE /appointments/{id}`?**

`DELETE /appointments/5` bi značio "ovaj resurs više ne postoji". Otkazani termin ipak **postoji**: ostaje u bazi sa
statusom `CANCELLED` i datumom otkazivanja, a pacijent ga vidi u povijesti (spec: *"Cancel is an action, not a
delete"*). Spec za otkazani budući termin čak kaže da ostaje među nadolazećima, *"so the patient sees it was
cancelled"* (R-07).

`POST /appointments/5/cancel` je **akcija** nad postojećim resursom: mijenja mu stanje, ali ga ne uklanja. Isti
obrazac se koristi za druge akcije koje nisu obično čitanje ili brisanje ("pošalji", "odobri", "arhiviraj").

Usput, `DELETE` bi trebao biti idempotentan u smislu "nakon njega resurs ne postoji", pa bi drugi `DELETE` vraćao
404. Kod otkazivanja želimo da drugi poziv vrati **isti uspješan odgovor** s otkazanim terminom.

**2. Zašto ponovno otkazivanje već otkazanog termina vraća 200, a ne grešku?**

Zato što je otkazivanje **idempotentno**: ponavljanje daje isti rezultat kao prvo izvršavanje.

Mobilna mreža je nepouzdana. Aplikacija pošalje otkazivanje, server ga izvrši, ali odgovor se izgubi (tunel, slab
signal). Aplikacija ne zna je li uspjelo, pa pošalje ponovno. Kad bi drugi poziv vratio grešku ("termin se ne može
otkazati"), korisnik bi vidio grešku za nešto što je **uspjelo**.

S idempotentnim otkazivanjem drugi poziv vrati 200 i trenutno stanje (`status: "cancelled"`, isti `cancelledAt`), a
aplikacija samo prikaže da je termin otkazan. U bazi se ništa ne mijenja: provjera je pokazala isti `cancelledAt`
nakon drugog poziva. Spec: *"Already cancelled by this patient: returns the current state (idempotent, safe to
retry)"*.

**3. Što je optimistic locking i kako `@Version` sprječava "lost update"? Kako izgleda SQL?**

**Lost update** je kad dvije transakcije pročitaju isti redak, svaka napravi svoju promjenu, a druga tiho pregazi
prvu. Primjer: pacijent otkazuje termin točno kad ga job (M15) prebacuje u `DONE`. Obje strane su pročitale `BOOKED` i
obje misle da smiju, pa termin završi u stanju koje ovisi o tome tko je bio zadnji.

**Optimistic locking** to sprječava brojačem verzije. `@Version var version: Long` na entitetu kaže Hibernateu da
svaki `UPDATE` napiše ovako:
```sql
update appointment set status=?, cancelled_at=?, ..., version=1
where id=5 and version=0
```
- `set version = 1`: svaka promjena poveća verziju;
- `where ... and version = 0`: update vrijedi **samo** ako je verzija ista kao kad sam termin pročitao.

Ako je netko u međuvremenu promijenio termin, verzija je već 1, pa `where` ne pronađe nijedan redak. Hibernate vidi "0
redaka promijenjeno" i baci exception, a mi ga pretvorimo u `409 APPOINTMENT_NOT_CANCELLABLE`. Druga promjena ne
pregazi prvu, nego se odbije.

**4. Koja je razlika između optimistic i pessimistic lockinga, i zašto ovdje optimistic?**

| | Optimistic | Pessimistic |
|---|---|---|
| Kada provjerava | pri **zapisu** (`WHERE version = ?`) | pri **čitanju**: zaključa redak (`SELECT ... FOR UPDATE`) |
| Što rade ostali | čitaju i rade normalno; sukob se otkrije tek pri zapisu | **čekaju** dok prvi ne završi transakciju |
| Cijena | ponekad odbijen zapis (409 ili retry) | čekanje, sporiji sustav, mogući deadlockovi |
| Dobar kad | sukobi su **rijetki** | sukobi su česti, a odbijanje je skupo |

Ovdje je sukob rijedak: pacijent bi morao otkazati termin **točno** u trenutku kad ga job prebacuje u `DONE`, a to
se događa tek kad je termin već počeo, kad ga ionako nije moguće otkazati. Zaključavati redak pri svakom čitanju
termina (a liste se čitaju puno češće nego što se otkazuje) bilo bi skupo za nešto što se praktički ne događa.

Usput, za rezervaciju (M13) problem nije bio isti redak nego **novi** redak, pa ga ne rješava ni jedan ni drugi
locking, nego unique indeks.

**5. Zašto u `cancel()` ne treba `save()`, a ipak zovemo `flush()`?**

**Bez `save()`:** termin je učitan u ovoj transakciji (`findByIdAndPatientId`), pa ga Hibernate prati (*managed*).
Kad mu promijenimo `status` i `cancelledAt`, **dirty checking** to primijeti i sam napravi `UPDATE` (M7). `save()` je
potreban samo za **nove** entitete, koje Hibernate još ne prati (kao `Appointment(...)` u M13).

**Ipak `flush()`:** bez njega bi se `UPDATE` izvršio tek na kraju transakcije, pri commitu, nakon što metoda već
završi. Ako bi tada provjera verzije pala, exception bi izletio **izvan** našeg `try` bloka i klijent bi dobio 500
umjesto 409.

`flush()` kaže: "pošalji `UPDATE` sada". Provjera verzije se tako izvrši unutar `try`, pa sukob možemo prevesti u
`AppointmentNotCancellableException`. Isti razlog kao `saveAndFlush` u M13: grešku baze želimo dobiti točno na mjestu
gdje je znamo obraditi.
