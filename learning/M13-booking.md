# M13: Rezervacija termina (R-01 do R-04)

## Teorija

### Pravila

| ID | Pravilo | Greška |
|---|---|---|
| **R-01** | slot mora postojati i pripadati aktivnom doktoru | `422 SLOT_NOT_OFFERED` / `422 DOCTOR_UNAVAILABLE` |
| **R-02** | slot mora biti u budućnosti (`startsAt > now`) | `422 SLOT_IN_PAST` |
| **R-03** | slot ne smije imati drugi `BOOKED` ili `DONE` termin. **Mora vrijediti i kad dva requesta stignu istovremeno.** | `409 SLOT_TAKEN` |
| **R-04** | pacijent ne smije imati drugi `BOOKED` termin u istom trenutku | `409 PATIENT_BUSY` |

**Zašto 422, a ne 404, za nepoznat slot:** URL `/me/appointments` postoji. Ne postoji samo slot na koji se tijelo
requesta poziva. 404 bi značio "ova adresa ne postoji", a 422 (*Unprocessable Content*) znači "request je ispravnog
oblika, ali se ne može izvršiti".

**409 vs 422:** 409 (*Conflict*) je sukob s trenutnim stanjem, koje se može promijeniti (slot se oslobodi ako netko
otkaže). 422 je problem samog zahtjeva (slot u prošlosti nikad neće postati budući).

### Rule klasa koja vraća problem, ne boolean

Spec: *"R-01 … R-05 in rule classes, returning a specific problem, never a boolean that loses the reason."*

```kotlin
enum class BookingProblem(val code: ErrorCode) {
    DOCTOR_UNAVAILABLE(ErrorCode.DOCTOR_UNAVAILABLE),
    SLOT_IN_PAST(ErrorCode.SLOT_IN_PAST),
    SLOT_TAKEN(ErrorCode.SLOT_TAKEN),
    PATIENT_BUSY(ErrorCode.PATIENT_BUSY),
}

fun checkBooking(doctorActive: Boolean, slotStartsAt: Instant, slotTaken: Boolean, patientBusy: Boolean): BookingProblem? =
    when {
        !doctorActive -> BookingProblem.DOCTOR_UNAVAILABLE
        !slotStartsAt.isAfter(now()) -> BookingProblem.SLOT_IN_PAST
        slotTaken -> BookingProblem.SLOT_TAKEN
        patientBusy -> BookingProblem.PATIENT_BUSY
        else -> null
    }
```

- `canBook(): Boolean` bi rekao samo "ne". Servis ne bi znao **zašto**, pa ne bi mogao vratiti točan kod.
- `null` znači "nema problema, može se rezervirati".
- Imena odgovaraju `BookingProblem` vrijednostima u Android aplikaciji (spec, Dodatak A).
- **Redoslijed provjera je bitan:** prvo trajni problemi (neaktivan doktor, prošlost), pa privremeni (zauzeto).
  Ako je slot i u prošlosti i zauzet, klijent dobije `SLOT_IN_PAST`, jer je to pravi razlog: ni oslobađanje ga ne bi
  učinilo rezervabilnim.

### Provjera pa insert: race condition

Servis prvo provjeri pravila (`existsBy...`), pa spremi termin. Između provjere i spremanja postoji vremenski prozor:

```
Ivana: provjeri slot 7 → slobodan ─────────────→ insert ✅
Marko:          provjeri slot 7 → slobodan ─────────────→ insert ❌ unique indeks odbije
```

Provjera u servisu daje **precizan kod u uobičajenom slučaju** (99,9 % requestova). Parcijalni unique indeks iz M10
(`uq_appointment_active_slot`) je **garancija** za istovremene requestove. Spec: *"The service still checks first
(to return a precise error code in the common case), but the index is what guarantees correctness."*

### Prevođenje greške baze po imenu ograničenja

Kad indeks odbije insert, Spring baci `DataIntegrityViolationException`. U njemu je Hibernateov
`ConstraintViolationException` s imenom ograničenja:

```kotlin
try {
    appointmentRepository.saveAndFlush(appointment)
} catch (ex: DataIntegrityViolationException) {
    val constraint = (ex.cause as? org.hibernate.exception.ConstraintViolationException)?.constraintName
    throw when (constraint) {
        "uq_appointment_active_slot" -> BookingRejectedException(BookingProblem.SLOT_TAKEN)
        "uq_appointment_patient_booked_time" -> BookingRejectedException(BookingProblem.PATIENT_BUSY)
        else -> ex     // neka druga greška: ne skrivaj je
    }
}
```

- **`saveAndFlush`, a ne `save`:** `saveAndFlush` garantira da se `INSERT` izvrši **odmah**, pa greška indeksa izleti
  unutar `try`. Obični `save` to garantira samo ovisno o strategiji id-a: s našim `GenerationType.IDENTITY` Hibernate
  ionako mora odmah izvršiti `INSERT` (treba id od baze), ali s npr. `GenerationType.SEQUENCE` bi `INSERT` odgodio do
  kraja transakcije, izvan `try` bloka, i greška se ne bi mogla prevesti. `saveAndFlush` radi u oba slučaja i jasno
  pokazuje namjeru.
- **Uvijek baci dalje.** Kad greška baze izleti, Spring transakciju označi za rollback. Ako je uhvatiš i nastaviš kao
  da je sve u redu, na kraju metode dobiješ `UnexpectedRollbackException` i 500. To smo vidjeli pri pripremi ovog
  modula. Bacanjem `BookingRejectedException` transakcija se uredno poništi, a klijent dobije 409.
- **Nepoznato ograničenje se ne skriva.** Ako je pala neka druga provjera baze (npr. foreign key), to je bug i treba
  završiti kao 500 s logom, a ne kao lažni 409.

### Slobodni slotovi: drugi dio definicije

Spec: *"A slot is free when it starts in the future and has no appointment in status `BOOKED` or `DONE`."* U M8 smo
provjeravali samo vrijeme. Sada dodajemo i drugi uvjet:

```sql
and not exists (
    select 1 from Appointment a
    where a.slot = s and a.status <> :cancelled
)
```

Otkazani termin ne zauzima slot (R-06), pa slot nakon otkazivanja opet postaje slobodan. Ovo je isti uvjet kao u
parcijalnom indeksu (`WHERE status <> 'CANCELLED'`).

### `201 Created` i `Location`

```kotlin
@PostMapping
fun book(@Valid @RequestBody request: BookAppointmentRequest): ResponseEntity<AppointmentResponse> {
    val appointment = appointmentService.book(currentPatientProvider.get().id, request)
    return ResponseEntity
        .created(URI.create("/api/v1/me/appointments/${appointment.id}"))
        .body(appointment)
}
```

- **201** (*Created*) znači da je nastao novi resurs.
- Header **`Location`** kaže gdje ga klijent može ponovno dohvatiti (detalji termina).
- U tijelu je cijeli termin, isti oblik kao `GET /me/appointments/{id}`, pa aplikacija ne mora raditi još jedan
  request.

### `getReferenceById` za pacijenta

```kotlin
val patient = patientRepository.getReferenceById(patientId)
```

Za insert termina Hibernateu treba samo **id** pacijenta (za stupac `patient_id`), a ne ime i OIB.
`getReferenceById` vrati lazy proxy bez upita u bazu. `findById` bi bespotrebno učitao cijelog pacijenta.

## Zadatak

1. **`appointment/BookingProblem.kt`:** enum s četiri problema i njihovim `ErrorCode`.
2. **`AppointmentRules.checkBooking(...)`:** iz teorije, s istim redoslijedom provjera.
3. **Exceptioni** u `appointment/exception/`:
   - `SlotNotOfferedException(slotId)` → `SLOT_NOT_OFFERED`;
   - `BookingRejectedException(problem: BookingProblem)` → `problem.code`, `detail` npr. `"Slot is already taken."`.
4. **Repozitoriji:**
   - `SlotRepository`: `@EntityGraph(["doctor"])` metoda za slot po id-u, jer servis treba doktora;
   - `AppointmentRepository`: `existsBySlotIdAndStatusNot(slotId, status)` (R-03) i
     `existsByPatientIdAndStartsAtAndStatus(patientId, startsAt, status)` (R-04).
5. **`AppointmentService.book(patientId, request): AppointmentResponse`**, s `@Transactional` (bez `readOnly`):
   1. slot ili `SlotNotOfferedException`;
   2. `slotTaken` i `patientBusy` preko `exists` upita;
   3. `rules.checkBooking(...)`, i ako vrati problem, baci `BookingRejectedException`;
   4. novi `Appointment` (`status = BOOKED`, `createdAt = rules.now()`, pacijent preko `getReferenceById`);
   5. `saveAndFlush` u `try`, s prevođenjem `DataIntegrityViolationException` iz teorije;
   6. vrati `toResponse()`.
6. **`AppointmentController`:** `POST` iz teorije, `201` + `Location`.
7. **`SlotRepository.findFreeSlots`:** dodaj `not exists` uvjet i parametar `cancelled: AppointmentStatus`. U
   `DoctorService` proslijedi `AppointmentStatus.CANCELLED`.
8. **`GlobalExceptionHandler`:** za nepoznato polje u JSON-u dodaj grešku u `errors`. Kad je uzrok
   `HttpMessageNotReadableException` Jacksonov `tools.jackson.databind.exc.UnrecognizedPropertyException`, iz njega
   uzmi `propertyName` → `FieldError(propertyName, "is not a known field")`.
9. **Testovi:**
   - `AppointmentRulesTest`: `checkBooking` za svaki problem, "točno sada" je `SLOT_IN_PAST`, redoslijed (prošli i
     zauzeti slot daje `SLOT_IN_PAST`) i sve ispravno daje `null`;
   - `AppointmentControllerTest` (POST): uspjeh je `201` s `Location`; bez `slotId` greška na `slotId`; predugačka
     bilješka; `{"slotID": 1}` greška na `slotID`; neispravan JSON 400; `BookingRejectedException(SLOT_TAKEN)` iz
     servisa daje `409 SLOT_TAKEN`.
10. **Provjera** (`http/booking.http`, na svježoj bazi nakon `down -v`):
    - rezerviraj slobodan slot → 201, `Location`, slot nestane iz `/doctors/{id}/slots`;
    - ponovno isti slot → `409 SLOT_TAKEN`;
    - nepostojeći slot → `422 SLOT_NOT_OFFERED`;
    - slot neaktivnog doktora → `422 DOCTOR_UNAVAILABLE`;
    - prošli slot → `422 SLOT_IN_PAST`;
    - slot drugog doktora u isto vrijeme kao Ivanin rezervirani termin → `409 PATIENT_BUSY`;
    - nova rezervacija se pojavi u `GET /me/appointments?scope=upcoming`.

    Pravi test istovremenih requestova (dvije dretve, isti slot) dolazi u M16, protiv prave baze.

## Pitanja i odgovori

**1. Zašto je nepoznat slot 422, a ne 404? I koja je razlika između 409 i 422?**

**422, a ne 404:** 404 znači "**adresa** ne postoji". Ovdje adresa postoji: `POST /api/v1/me/appointments` je ispravan
endpoint. Ne postoji samo slot na koji se **tijelo** requesta poziva. 422 (*Unprocessable Content*) znači "request je
ispravnog oblika i adresa postoji, ali sadržaj ne mogu obraditi". Spec: *"`422`, not `404`: the URL exists, the
referenced slot does not."*

Za klijenta je razlika bitna: 404 bi mogao značiti krivi URL u aplikaciji (bug), a 422 jasno kaže da je problem u
podacima koje je korisnik odabrao.

**409 vs 422:**
- **409** (*Conflict*) je sukob s **trenutnim stanjem**, koje se može promijeniti: `SLOT_TAKEN` (netko je bio brži, a
  slot se oslobodi ako ga otkaže) i `PATIENT_BUSY` (pacijent otkaže drugi termin i onda može rezervirati ovaj).
- **422** je problem **samog zahtjeva**, koji ne prolazi bez obzira na stanje: `SLOT_IN_PAST` (prošli slot nikad neće
  postati budući), `SLOT_NOT_OFFERED`, `DOCTOR_UNAVAILABLE`.

Aplikacija iz toga zna i što ponuditi korisniku: kod 409 "odaberi drugi termin ili pokušaj kasnije", a kod 422
"osvježi popis, ovaj termin više nije u ponudi".

**2. Zašto `checkBooking` vraća `BookingProblem?`, a ne `Boolean`? Zašto je redoslijed provjera bitan?**

**`BookingProblem?` umjesto `Boolean`:** `canBook(): Boolean` bi rekao samo "ne". Servis ne bi znao **zašto**, pa ne
bi mogao vratiti točan kod (`SLOT_TAKEN`, `SLOT_IN_PAST`...), a aplikacija ne bi mogla prikazati pravu poruku. Spec:
*"returning a specific problem, never a boolean that loses the reason."* `null` znači "nema problema, može se
rezervirati", pa se u servisu čita prirodno: `checkBooking(...)?.let { throw ... }`.

**Redoslijed:** kad je više pravila prekršeno odjednom, klijent dobije **jedan** kod, i to treba biti onaj koji
opisuje **pravi** razlog. Prvo idu trajni problemi, pa privremeni:
1. neaktivan doktor: kod njega se ne može rezervirati ništa;
2. slot u prošlosti: nikad neće postati rezervabilan;
3. slot zauzet: može se osloboditi;
4. pacijent zauzet: može se riješiti otkazivanjem drugog termina.

Primjer: slot je i u prošlosti i zauzet. `SLOT_TAKEN` bi zavarao korisnika ("pričekat ću da se oslobodi"), a
`SLOT_IN_PAST` je istina. Test `permanent problems win over temporary ones` provjerava taj redoslijed.

**3. Ako servis već provjeri je li slot zauzet, zašto treba i unique indeks?**

Zato što između **provjere** i **inserta** postoji vremenski prozor. Dva requesta za isti slot mogu stići gotovo
istovremeno:

```
Ivana: exists? → ne ──────────→ insert ✅
Marko:      exists? → ne ──────────→ insert   ← bez indeksa: drugi termin za isti slot!
```

Oba requesta provjere prije nego što je itko išta spremio, pa oba dobiju odgovor "slobodno". Provjera u Kotlinu to
**ne može** spriječiti, jer je svaki request u svojoj transakciji i ne vidi tuđi nespremljeni insert.

Unique indeks provjerava **baza**, i to atomično: od dva istovremena inserta prođe samo jedan, a drugi dobije grešku,
bez obzira na to koliko requestova ili koliko instanci aplikacije radi.

Uloge su podijeljene:
- **provjera u servisu** daje precizan kod u uobičajenom slučaju (99,9 % requestova), bez oslanjanja na grešku baze;
- **indeks** je **garancija** za rijedak slučaj istovremenih requestova.

Spec: *"Two patients must never get the same slot"* i *"enforced by the database, not by a check-then-insert in
Java."* Test s dvije dretve koji to dokazuje dolazi u M16.

**4. Zašto `saveAndFlush` umjesto `save`, i zašto se uhvaćena greška baze mora baciti dalje?**

**`saveAndFlush`:** greška unique indeksa dolazi iz **baze**, kad baza dobije `INSERT`. Da bismo je uhvatili u
`try` i prevedli u `SLOT_TAKEN`, `INSERT` se mora izvršiti **unutar** `try` bloka. `saveAndFlush` to garantira:
"pošalji SQL odmah". Obični `save` bi to radio samo ovisno o strategiji id-a. Kod nas, s `IDENTITY`, i on šalje
`INSERT` odmah (treba id od baze), ali uz npr. `SEQUENCE` bi `INSERT` odgodio do commita, izvan `try` bloka, i greška
se ne bi mogla uhvatiti.

**Baciti dalje:** kad greška baze izleti, Spring cijelu transakciju označi kao **rollback-only**: "ova transakcija se
mora poništiti". Ako grešku uhvatiš i metoda normalno završi (npr. vrati neku vrijednost), Spring na kraju pokuša
commit, otkrije oznaku i baci `UnexpectedRollbackException`, a klijent dobije 500. To se dogodilo i u pripremi ovog
modula.

Kad baciš `BookingRejectedException`, metoda završi exceptionom, pa Spring napravi uredan rollback, a advice pretvori
exception u 409.

**5. Zašto se nepoznato ograničenje ne prevodi u 409?**

Zato što bi 409 tada bio **laž**. Prevodimo samo dva ograničenja čije značenje točno znamo:
- `uq_appointment_active_slot` znači "slot je zauzet";
- `uq_appointment_patient_booked_time` znači "pacijent je zauzet".

Svaka druga greška baze (npr. foreign key prema nepostojećem pacijentu, `CHECK` na statusu, `NOT NULL`) znači da je
u **našem kodu bug**, a ne da je klijent nešto krivo napravio. Kad bi se i to pretvorilo u `SLOT_TAKEN`:
- klijent bi dobio krivu poruku ("termin je zauzet") za grešku koja s tim nema veze;
- bug bi ostao **skriven**: nema 500, nema stack tracea u logu, nitko ne bi znao da nešto ne radi.

S `else -> ex` nepoznata greška izleti dalje, `GlobalExceptionHandler` je logira sa stack traceom i vrati
`500 INTERNAL_ERROR`. Bug se odmah vidi.

**6. Zašto `getReferenceById` za pacijenta, a ne `findById`?**

Za `INSERT` termina Hibernateu od pacijenta treba samo **id**, za stupac `patient_id`. Ime i OIB nisu potrebni.

- **`findById(patientId)`** bi izvršio `select ... from patient where id = ?` i učitao cijelog pacijenta, uključujući
  OIB koji u M18 treba i dekriptirati. To je nepotreban upit.
- **`getReferenceById(patientId)`** vrati **lazy proxy**: objekt koji zna samo id. Upit u bazu se ne izvrši, osim ako
  netko kasnije pristupi `patient.name` ili sličnom.

Jedina cijena je što `getReferenceById` ne provjerava postoji li pacijent. Kad ne bi postojao, foreign key bi odbio
insert. Ovdje to nije problem, jer `patientId` uvijek dolazi od trenutnog pacijenta (`CurrentPatientProvider`, a od
M17 iz tokena), pa pacijent sigurno postoji.
