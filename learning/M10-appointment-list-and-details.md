# M10: Lista i detalji termina (R-07, R-08)

## Teorija

### Pravila iz speca

| ID | Pravilo |
|---|---|
| **R-07** | **Upcoming** = `startsAt > now` i status nije `DONE`. Otkazani budući termin ostaje upcoming (pacijent vidi da je otkazan). Sve ostalo je **past**. Termin koji počinje točno sada je past. |
| **R-08** | Upcoming je sortiran po `startsAt` uzlazno, past silazno. Kod istog vremena odlučuje `id`, u istom smjeru, da poredak bude stabilan. `all` je sortiran kao upcoming. |
| **R-09** | Pacijent vidi samo svoje termine. Tuđi termin se ponaša kao da ne postoji: **404**, ne 403. |
| **R-05** | Otkazati se može samo `BOOKED` termin sa `startsAt > now`. Ovdje ga trebamo za polje `cancellable`. |

### Rule klasa

Spec: *"Business rules (can this be booked, can this be cancelled, is this upcoming) live in rule classes that take a
`java.time.Clock`, so they are tested without Spring and without a database."*

```kotlin
@Component
class AppointmentRules(private val clock: Clock) {

    fun now(): Instant = Instant.now(clock)

    fun isUpcoming(status: AppointmentStatus, startsAt: Instant): Boolean =
        startsAt.isAfter(now()) && status != AppointmentStatus.DONE

    fun isCancellable(status: AppointmentStatus, startsAt: Instant): Boolean =
        status == AppointmentStatus.BOOKED && startsAt.isAfter(now())
}
```

- Prima **jednostavne vrijednosti** (`status`, `startsAt`), a ne cijeli entitet. Test ne mora graditi pacijenta,
  doktora, kliniku i slot da bi provjerio jedno pravilo.
- `@Component` je samo da je Spring može ubaciti u servis. U testu je napraviš ručno:
  `AppointmentRules(Clock.fixed(...))`.
- `isAfter` je **strogo** veće, pa termin koji počinje točno sada nije ni upcoming ni cancellable. Upravo to R-07 i
  R-05 traže.

### Isto pravilo na dva mjesta: u Kotlinu i u upitu

Za `cancellable` pravilo provjeravamo u Kotlinu, za svaki termin u odgovoru. Za **filtriranje** liste (`scope`) to ne
možemo: s paginacijom baza mora znati koji termini idu na koju stranicu, pa uvjet mora biti u upitu:

```sql
-- upcoming
where a.patient.id = :patientId and a.startsAt > :now and a.status <> :done
-- past: točna negacija upcominga
where a.patient.id = :patientId and (a.startsAt <= :now or a.status = :done)
```

Ovo je isto pravilo (R-07) napisano dvaput. Zato su testovi bitni: rule klasa se testira unit testom, a upit
integracijskim testom (M16).

**Svaki termin je u točno jednoj grupi:** "past" je doslovno `not (upcoming)`. Po De Morganu,
`not (A and B)` = `(not A) or (not B)`.

### Paginacija

```kotlin
val pageable = PageRequest.of(page, size, Sort.by(Sort.Order.asc("startsAt"), Sort.Order.asc("id")))
val result: Page<Appointment> = appointmentRepository.findUpcoming(patientId, now, DONE, pageable)
```

- `Pageable` kaže **koju stranicu**, **koliko elemenata** i **kako sortirano**. Spring Data doda u SQL
  `order by ... offset ... fetch first ... rows only`.
- `Page<T>` vraća elemente stranice **i** ukupan broj (`totalElements`, `totalPages`). Za ukupan broj Spring Data
  izvrši dodatni `count` upit. Ako je na prvoj stranici manje elemenata od `size`, zna ukupan broj i bez njega.
- `Sort` koristi imena **propertyja** (`startsAt`), ne stupaca.
- `page.map { ... }` pretvara `Page<Appointment>` u `Page<AppointmentResponse>` i zadržava podatke o stranicama.

Odgovor iz speca nije Springov `Page` (koji ima puno internih polja), nego vlastiti oblik:
```kotlin
data class PageResponse<T : Any>(val items: List<T>, val page: Int, val size: Int, val totalItems: Long, val totalPages: Int)
```
`T : Any` je potreban jer Spring Data `Page<T>` ne dopušta nullable tip.

### Sortiranje kao dio scopea

Svaki scope ima svoj smjer sortiranja (R-08), pa ga je zgodno držati uz scope:

```kotlin
enum class AppointmentScope(val sort: Sort) {
    UPCOMING(Sort.by(Sort.Order.asc("startsAt"), Sort.Order.asc("id"))),
    PAST(Sort.by(Sort.Order.desc("startsAt"), Sort.Order.desc("id"))),
    ALL(UPCOMING.sort),
}
```

### Enum u URL-u i u JSON-u

- **U URL-u:** `?scope=upcoming`. Spring po defaultu pretvara `String` u enum po **točnom** imenu (`UPCOMING`).
  Vlastiti `Converter<String, AppointmentScope>` (kao `@Component`) to radi bez obzira na velika i mala slova, a za
  nepoznatu vrijednost (`?scope=soon`) baci exception koji Spring pretvori u 400.
- **U JSON-u:** spec traži `"status": "booked"`. U DTO-u je `status: String`, a mapper radi
  `status.name.lowercase()`. Enum u entitetu ostaje `BOOKED`, jer u bazi stoji `'BOOKED'` (vidi `CHECK` u migraciji).

### Upiti ograničeni na pacijenta (R-09)

```kotlin
fun findByIdAndPatientId(id: Long, patientId: Long): Appointment?
```

Spec: *"Every appointment query is scoped by the current patient's id in the repository method itself, not filtered
afterwards in Java."* Zašto ne `findById(id)` pa provjera `if (appointment.patient.id != patientId)`:
- lako je **zaboraviti** provjeru u nekom novom endpointu;
- tuđi termin se ipak **učita** iz baze (i može završiti u logu ili cacheu).

Ovako tuđi termin za upit jednostavno ne postoji, pa je odgovor isti kao za nepostojeći: **404**. Da je odgovor 403,
napadač bi isprobavanjem id-eva saznao koji termini postoje.

### Entitet `Appointment`

```kotlin
class Appointment(
    @ManyToOne(fetch = LAZY, optional = false) @JoinColumn(name = "patient_id") val patient: Patient,
    @ManyToOne(fetch = LAZY, optional = false) @JoinColumn(name = "slot_id") val slot: Slot,
    @ManyToOne(fetch = LAZY, optional = false) @JoinColumn(name = "doctor_id") val doctor: Doctor = slot.doctor,
    @Column(updatable = false) val startsAt: Instant = slot.startsAt,
    @Enumerated(EnumType.STRING) var status: AppointmentStatus,
    var note: String?,
    @Column(updatable = false) val createdAt: Instant,
    var cancelledAt: Instant? = null,
) {
    @Id @GeneratedValue(strategy = IDENTITY) var id: Long? = null
    @Version var version: Long = 0
}
```

- **`doctor` i `startsAt` su kopirani iz slota** (spec: *"Copied from the slot, for querying"*). Upiti po
  pacijentu i vremenu ne moraju JOIN-ati slot, a `startsAt` je potreban za unique indeks "pacijent nije zauzet" (M13).
- **`val` i `updatable = false`** za ono što se nakon kreiranja ne smije mijenjati. Spec: *"`startsAt` ... immutable"*.
- **`@Enumerated(EnumType.STRING)`** sprema ime (`'BOOKED'`). Default (`ORDINAL`) bi spremao redni broj (0, 1, 2), pa
  bi promjena redoslijeda u enumu tiho promijenila značenje svih podataka.
- **`@Version`** je optimistic locking za M14. Zasad samo postoji.

### Migracija

`V3__appointment.sql` sadrži tablicu `appointment` i sva tri indeksa iz speca, uključujući dva **parcijalna unique
indeksa** (`... WHERE status <> 'CANCELLED'`). Oni rade tek kad počnemo spremati termine (M13), ali pripadaju shemi
tablice, pa idu u istu migraciju.

## Zadatak

1. **`V3__appointment.sql`:** tablica `appointment`, `uq_appointment_active_slot`,
   `uq_appointment_patient_booked_time` i `ix_appointment_patient_starts` iz `SPEC.md` (§5).
2. **Paket `appointment/`:**
   ```
   appointment/
   ├── AppointmentController.kt        GET /api/v1/me/appointments, GET /api/v1/me/appointments/{id}
   ├── AppointmentService.kt
   ├── AppointmentRules.kt             isUpcoming, isCancellable, now (s Clockom)
   ├── AppointmentScope.kt             UPCOMING, PAST, ALL, svaki sa svojim Sort
   ├── AppointmentScopeConverter.kt    "upcoming" → UPCOMING, nepoznato → exception
   ├── AppointmentMapper.kt            Appointment.toResponse(cancellable)
   ├── entity/Appointment.kt
   ├── entity/AppointmentStatus.kt     BOOKED, CANCELLED, DONE
   ├── repository/AppointmentRepository.kt
   ├── exception/AppointmentNotFoundException.kt   404
   └── dto/AppointmentResponse.kt      sva polja iz speca
   common/
   └── PageResponse.kt                 items, page, size, totalItems, totalPages
   ```
3. **Repozitorij:** `findByIdAndPatientId`, `findAllByPatientId(patientId, pageable)`, te `findUpcoming` i `findPast`
   s `@Query` iz teorije. Status `DONE` proslijedi kao parametar (`:done`). Sve četiri metode s
   `@EntityGraph(attributePaths = ["doctor", "doctor.clinic", "slot"])`, jer mapper treba doktora, kliniku i sobu
   slota.
4. **Mapper:** `startsAt`, `createdAt` i `cancelledAt` u zoni klinike; `room = slot.room ?: doctor.defaultRoom`;
   `status = status.name.lowercase()`.
5. **Servis:** `getAppointments(patientId, scope, page, size): PageResponse<AppointmentResponse>` i
   `getAppointment(patientId, id)`. `cancellable` računa `rules.isCancellable(...)`.
6. **Kontroler:** `scope` (default `ALL`), `page` (default `0`), `size` (default `50`). Pacijent iz
   `CurrentPatientProvider`.
7. **Seeder:**
   - drugi pacijent: **Marko Marić**, OIB `69435151530`, za provjeru R-09;
   - za Ivanu termini koji pokrivaju sve slučajeve (svaki termin dobije **vlastiti** slot): prošli `DONE`, prošli
     `CANCELLED`, prošli `BOOKED` (job koji ga prebacuje u `DONE` dolazi u M15), budući `CANCELLED`, budući `BOOKED`;
   - za Marka jedan budući `BOOKED`;
   - `docker compose down -v` + `up -d`.
8. **`AppointmentRulesTest`** s fiksnim `Clock`-om:
   - `isUpcoming`: budući `BOOKED` da, budući `CANCELLED` **da**, budući `DONE` ne, prošli ne, **točno sada ne**;
   - `isCancellable`: budući `BOOKED` da, budući `CANCELLED` ne, `DONE` ne, prošli ne, **točno sada ne**;
   - `AppointmentScope`: `PAST` je silazno po `startsAt` pa `id`, a `ALL` je isto kao `UPCOMING`.
9. **Provjera** (`http/appointments.http`):
   - `scope=upcoming`: otkazani budući i rezervirani budući, uzlazno;
   - `scope=past`: silazno, uključujući prošli `BOOKED`;
   - `scope=all&size=2&page=0` i `page=1`: `totalItems` i `totalPages` su ispravni;
   - `scope=UPCOMING` radi, `scope=soon` je 400;
   - Markov termin (`/me/appointments/<njegov id>`) je **404**;
   - SQL log: koliko upita ima prva stranica, a koliko druga? Zašto?
10. **Poznate rupe** (samo zabilježi, ne popravljaj):
    - `page=-1` i `size=0` vraćaju **500**, a `size=1000` prolazi. Validaciju radimo u M12;
    - slot budućeg rezerviranog termina se i dalje nudi u `/doctors/{id}/slots`. Uvjet "nema aktivnog termina"
      dodajemo u M13.

## Pitanja i odgovori

**1. Zašto otkazani budući termin spada u "upcoming", a rezervirani termin koji je počeo prije sat vremena u "past"?**

Grupe nisu podijeljene po statusu, nego po pitanju **"čeka li me ovo još?"**, prema R-07: upcoming je
`startsAt > now` **i** status nije `DONE`.

- **Otkazani budući termin** je u budućnosti i nije `DONE`, pa je upcoming. Namjera je da pacijent na popisu
  nadolazećih vidi da je termin koji je očekivao **otkazan**. Da otkazani termin odmah nestane u "prošle", pacijent
  bi mogao misliti da ga je zaboravio ili da se dogodila greška.
- **Rezervirani termin koji je počeo prije sat vremena** više nije u budućnosti (`startsAt <= now`), pa je past, iako
  još nije `DONE`. Status `DONE` postavlja tek job (M15), a do tada termin ne smije visjeti među nadolazećima.

Spec dodaje i rubni slučaj: termin koji počinje **točno sada** je past. Zato pravilo koristi strogo `isAfter`, a test
`appointment starting exactly now is past` to provjerava.

U seederu su to termini #4 (otkazani za 5 dana, upcoming) i #3 (`BOOKED` prije 2 dana, past).

**2. Zašto `AppointmentRules` prima `status` i `startsAt`, a ne cijeli `Appointment`?**

Pravilo ovisi samo o **dvije vrijednosti**: statusu i vremenu početka. Sve ostalo u entitetu (pacijent, doktor,
klinika, slot, bilješka) za pravilo je nebitno.

Kad bi pravilo primalo cijeli `Appointment`, svaki test bi morao napraviti pacijenta s ispravnim OIB-om, kliniku,
doktora i slot samo da bi provjerio "je li termin u budućnosti". Testovi bi bili dugi, a bitna informacija bi se
izgubila u postavljanju podataka.

S `isUpcoming(status, startsAt)` test je jedan red: `rules.isUpcoming(BOOKED, inOneHour)`. Odmah se vidi što se
testira.

Usput, pravilo tako ne ovisi o JPA-u: ne može slučajno okinuti lazy loading i radi s bilo kojim izvorom podataka.
To je ista ideja kao kod `DateWindow.resolve(from, to, today)`: daj funkciji točno ono što joj treba, ništa više.

**3. Zašto se `scope` filtrira u upitu, a `cancellable` računa u Kotlinu? Zar to nije isto pravilo napisano dvaput?**

Jest isto pravilo (R-07, odnosno R-05) na dva mjesta, i to namjerno, jer ga koriste dva različita posla:

- **`scope` mora biti u upitu zbog paginacije.** Baza mora znati koji termini idu na koju stranicu i koliko ih ima
  ukupno (`totalItems`). Kad bi dohvatili sve termine pa filtrirali u Kotlinu, `page=1&size=2` bi bio pogrešan
  (stranice bi se računale od nefiltrirane liste), a za pacijenta s tisuću termina dohvaćali bismo tisuću redaka za
  dva prikazana.
- **`cancellable` je izračun za svaki termin u odgovoru.** Ne filtrira ništa, nego dodaje polje. To je obična logika
  nad podacima koje već imamo, pa joj je mjesto u rule klasi, gdje se lako testira.

Rizik dvostrukog pravila je da se dvije verzije raziđu. Zato:
- Kotlin verziju pokriva `AppointmentRulesTest`;
- SQL verziju pokrivaju integracijski testovi protiv prave baze (M16);
- `past` je napisan kao **točna negacija** `upcoming` (De Morgan: `not (A and B)` = `not A or not B`), pa nijedan
  termin ne može ispasti iz obje grupe ili biti u obje.

**4. Zašto je sortiranje i po `id`-u, a ne samo po `startsAt`?**

Više termina može početi u **istom trenutku**: na primjer, otkazani termin i novi termin u isto vrijeme kod drugog
doktora, ili dva termina u istoj sekundi kod različitih doktora.

Kad je sortiranje samo po `startsAt`, baza za iste vrijednosti **ne garantira redoslijed**. Isti upit može jednom
vratiti A pa B, a drugi put B pa A. S paginacijom je to ozbiljan problem: termin na granici stranice može se pojaviti
**na obje stranice** ili **ni na jednoj**, ovisno o tome kako je baza taj put posložila retke.

`id` je jedinstven, pa sortiranje `startsAt, id` daje **potpuno određen** poredak: isti podaci uvijek daju istu
listu, a svaki termin je na točno jednoj stranici. Spec: *"ties broken by `id` in the same direction, so order is
stable between requests"*.

"U istom smjeru" znači: kod past je i `id` silazno, da noviji zapis (veći id) bude prvi, kao što je i noviji termin
prvi.

**5. Zašto tuđi termin vraća 404, a ne 403? I zašto je provjera u upitu, a ne `if` u servisu?**

**404, ne 403:** 403 (*Forbidden*) bi značio "ovaj termin postoji, ali nije tvoj". To je već informacija koju
napadač ne smije dobiti. Isprobavanjem id-eva (`/1`, `/2`, `/3`...) saznao bi koliko termina postoji i koji id-evi
pripadaju drugima. S 404 tuđi termin izgleda **potpuno isto** kao nepostojeći, pa iz odgovora ne može saznati ništa.
Spec: *"Another patient's appointment behaves as if it does not exist (`404`, not `403`), so ids cannot be probed."*

**U upitu, ne `if` u servisu:** `findByIdAndPatientId(id, patientId)` u SQL-u daje
`where id = ? and patient_id = ?`. Tuđi termin se nikad ne učita iz baze. Alternativa,
`findById(id)` pa `if (appointment.patient.id != patientId)`, ima dva problema:
- **lako se zaboravi:** svaki novi endpoint (otkazivanje u M14) bi morao ponoviti provjeru, a jedan propust znači
  curenje tuđih zdravstvenih podataka;
- **tuđi podaci se učitaju u memoriju**, pa mogu završiti u logu, cacheu ili poruci greške.

Kad je ograničenje u samom upitu, pogrešno ponašanje je teže napisati nego ispravno. Spec: *"scoped by the current
patient's id in the repository method itself, not filtered afterwards in Java."*

**6. Koliko SQL upita je imala prva stranica, a koliko druga, i zašto?**

Provjera je pokazala:
- **prva stranica** (`page=0`) imala je **2 upita**: jedan za trenutnog pacijenta (`CurrentPatientProvider`) i jedan za
  termine;
- **druga stranica** (`page=1&size=2`) imala je **3 upita**: isti ta dva, plus `select count(*)`.

Za `Page` Spring Data mora znati **ukupan broj** termina (`totalItems`, `totalPages`), a to obično traži zaseban
`count` upit. Na prvoj stranici je Spring Data pametan: ako je vraćeno manje elemenata od `size` (5 termina, `size=50`),
zna da je to **sve** i ukupan broj izračuna bez dodatnog upita. Na drugoj stranici to ne može znati, jer ne zna
koliko je redaka bilo prije, pa mora pitati bazu.

Upit za pacijenta nestaje u M17, kad pacijent dolazi iz tokena. Tada će biti 1 upit (prva stranica) ili 2 (ostale).

Kad `count` za velike tablice postane skup, postoji `Slice` umjesto `Page`: ne računa ukupan broj, nego samo zna
postoji li sljedeća stranica. Spec traži `totalItems`, pa ovdje koristimo `Page`.

**7. Zašto `@Enumerated(EnumType.STRING)`, a ne default?**

`@Enumerated` po defaultu koristi `EnumType.ORDINAL`: u bazu sprema **redni broj** vrijednosti u enumu
(`BOOKED` = 0, `CANCELLED` = 1, `DONE` = 2).

To je opasno jer značenje podataka ovisi o **redoslijedu u Kotlin kodu**:
- ako netko doda novi status na početak (npr. `PENDING, BOOKED, CANCELLED, DONE`), svi postojeći `0` u bazi tiho
  postaju `PENDING`, `1` postaje `BOOKED`... Svi termini u bazi promijene značenje bez ijedne greške;
- u bazi vidiš `status = 2` i ne znaš što to znači bez gledanja u kod.

`EnumType.STRING` sprema **ime** (`'BOOKED'`):
- redoslijed u enumu je nebitan;
- podaci su čitljivi u bazi;
- odgovara `CHECK (status IN ('BOOKED', 'CANCELLED', 'DONE'))` iz migracije i parcijalnim indeksima
  (`WHERE status = 'BOOKED'`), koji rade s tekstom.

Cijena je što preimenovanje vrijednosti u enumu traži Flyway migraciju (`UPDATE appointment SET status = ...`). To je
puno sigurnije od tihe promjene značenja.
