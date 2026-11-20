# M3: Slojevi i package-by-feature

## Teorija

### Tri sloja

```
HTTP ──▶ Controller ──▶ Service ──▶ Repository ──▶ podaci (zasad lista u memoriji, od M6 baza)
         HTTP ↔ Kotlin   pravila      pristup podacima
```

| Sloj | Odgovornost | Ne smije |
|---|---|---|
| **Controller** | Pretvara HTTP u poziv servisa i rezultat natrag u HTTP (status, JSON). | Sadržavati logiku, pristupati repozitoriju. |
| **Service** | Poslovna pravila i tok jednog slučaja upotrebe ("daj aktivne doktore za specijalnost"). Kasnije i transakcije. | Znati za HTTP (`ResponseEntity`, statusne kodove, headere). |
| **Repository** | Dohvat i spremanje podataka. | Odlučivati o poslovnim pravilima. |

To je ista ideja kao na Androidu (`ViewModel → UseCase → Repository`): svaki sloj ima jedan razlog za promjenu.

Zašto se trudimo:
- Isti servis može zvati više ulaza: kontroler, scheduled job (M15), možda kasnije admin API. Logika u kontroleru se ne
  može ponovno iskoristiti.
- Servis se testira kao obična Kotlin klasa, bez HTTP-a i bez Springa.
- Kad u M6 in-memory repozitorij zamijenimo bazom, kontroler i servis se ne mijenjaju.

### Model i DTO nisu isto

Do sada je `DoctorResponse` bio i "podatak" i "odgovor". Od sada ih razdvajamo:

- **Model** (`Doctor`, `Clinic`, `Slot`) opisuje kako stvari stvarno izgledaju: doktor *ima* kliniku, ima zastavicu
  `active`, ima `defaultRoom`. U M6 ovi modeli postaju JPA entiteti.
- **DTO** (`DoctorResponse`) je ono što klijent vidi: spljošteno (`clinic` je samo ime, `address` je na vrhu), bez
  internih polja (`active`).
- **Mapper** pretvara model u DTO. U Kotlinu je to najčešće extension funkcija: `fun Doctor.toResponse(): DoctorResponse`.

Pravilo iz speca: **modeli ne izlaze iz servisa**. Servis vraća DTO, pa kontroler nikad ne vidi model.

### Greške iz servisa

Servis ne zna za HTTP, pa ne može vratiti `ResponseEntity.notFound()`. Umjesto toga baca exception s *poslovnim*
značenjem: `DoctorNotFoundException(id)`.

Kako taj exception postaje 404? Zasad najjednostavnije, anotacijom na samoj klasi:

```kotlin
@ResponseStatus(HttpStatus.NOT_FOUND)
class DoctorNotFoundException(id: Long) : RuntimeException("Doctor $id not found")
```

Spring uhvati exception koji izleti iz kontrolera, vidi `@ResponseStatus` i vrati 404. U M11 ovo zamjenjujemo centralnim
`@RestControllerAdvice` koji vraća točan format iz speca, ali princip ostaje isti: servis baca, a netko na rubu
pretvara u HTTP.

### `@Repository`, `@Service`, `@Component`

Sve tri anotacije Springu kažu isto: "ovo je bean". Razlika je u namjeri (čitljivost), a `@Repository` usput dobiva i
prevođenje exceptiona iz baze u Springove exceptione. Za klase koje nisu ni servis ni repozitorij koristi `@Component`.

### Package-by-feature

```
doctor/
├── DoctorController.kt
├── DoctorService.kt
├── DoctorRepository.kt
├── DoctorMapper.kt
├── Doctor.kt              (model: Doctor, Clinic, Slot)
├── DoctorNotFoundException.kt
└── dto/
```

Alternativa je package-by-layer (`controllers/`, `services/`, `repositories/`). Kod nje jedna promjena ("dodaj filter po
klinici") dira tri foldera, a ništa ne može biti `internal` jer sve mora biti vidljivo preko paketa. Spec traži
package-by-feature.

## Zadatak

1. **Model** u `doctor/Doctor.kt`, obične Kotlin klase (zasad mogu biti `data class`, a u M6 postaju entiteti):
   - `Clinic(id, name, address)`
   - `Doctor(id, name, specialty, phone, defaultRoom: String?, clinic: Clinic, active: Boolean, slots: List<Slot>)`
   - `Slot(id, startsAt: OffsetDateTime, room: String?)`
2. **`DoctorRepository`** (`@Repository`) drži hardkodirane podatke iz M2, ali sada kao modele. Dodaj **jednog
   neaktivnog doktora** s nekoliko slotova. Metode:
   - `findAll(): List<Doctor>`
   - `findById(id: Long): Doctor?`
3. **`DoctorMapper.kt`** s extension funkcijama `Doctor.toResponse()` i `Slot.toResponse(doctor)`.
   - Pravilo iz speca: `room` slota je `slot.room`, a ako je `null`, onda `doctor.defaultRoom`.
4. **`DoctorService`** (`@Service`):
   - `getDoctors(specialty: String?): List<DoctorResponse>`: samo aktivni, filter po specijalnosti, sortirano po
     `name` pa `id`.
   - `getDoctor(id: Long): DoctorResponse`
   - `getFreeSlots(id: Long): List<FreeSlotResponse>`
   - Nepoznat **ili neaktivan** doktor baca `DoctorNotFoundException` (spec: "404 for an unknown or inactive doctor").
     Napravi jednu privatnu metodu za to, da se pravilo ne ponavlja.
5. **`DoctorController`** postaje tanak: svaka metoda je jedan red koji zove servis. Nema više `ResponseEntity`.
6. Provjeri sve pozive iz `http/doctors.http` i dodaj nove za neaktivnog doktora (`/doctors/{id}` i
   `/doctors/{id}/slots` moraju vratiti 404, a `/doctors` ga ne smije prikazati).
7. **Bonus, prvi test:** u `src/test/kotlin/.../doctor/DoctorServiceTest.kt` napravi `DoctorService(DoctorRepository())`
   ručno, bez Springa, i testiraj:
   - neaktivni doktor nije u listi;
   - `getDoctor` za neaktivnog baca `DoctorNotFoundException` (`assertFailsWith<DoctorNotFoundException> { ... }` iz
     `kotlin.test`).

## Pitanja i odgovori

**1. Filtriranje po specijalnosti i sortiranje premjestili smo iz kontrolera u servis. Zašto tamo, a ne u kontroler ili
repozitorij?**

Filtriranje aktivnih doktora i sortiranje su **poslovna pravila** iz speca ("inactive doctors are not listed", "sorted
by name, then id"), a pravila pripadaju servisu.

- **Ne u kontroler**, jer kontroler samo prevodi HTTP. Da je pravilo tamo, svaki drugi ulaz (scheduled job, budući admin
  API) morao bi ga ponoviti, a test pravila bi zahtijevao HTTP poziv.
- **Ne u repozitorij**, jer repozitorij samo dohvaća podatke, a ne odlučuje što je ispravan rezultat.

Napomena za M6: kad dođe baza, filtriranje (`WHERE active = true`) i sortiranje (`ORDER BY`) prebacujemo u upit, jer
baza to radi efikasnije od dohvaćanja svega pa filtriranja u memoriji. Ali *odluka* da se to radi i dalje je servisova:
on bira koju metodu repozitorija zove.

**2. Zašto servis baca `DoctorNotFoundException` umjesto da vrati `null` i pusti kontroler da odluči o 404?**

Servis ne zna za HTTP, i to je namjerno. Kad bi vratio `null`, **svaki** pozivatelj bi morao znati da `null` znači
"nema doktora" i sam odlučiti što s tim. U našem kodu to bi bila dva endpointa (`/{id}` i `/{id}/slots`) s istom
provjerom.

Exception s imenom `DoctorNotFoundException` nosi *značenje* ("doktor ne postoji ili nije aktivan"). Servis kaže **što**
se dogodilo, a rub aplikacije (zasad `@ResponseStatus`, od M11 `@RestControllerAdvice`) odlučuje **kako** to izgleda u
HTTP-u. Pravilo "nepoznat ili neaktivan = not found" je na jednom mjestu (`findActiveDoctor`), a kontroler ostaje jedan
red.

Usput: s `null` je lako slučajno vratiti 200 s praznim bodyjem. Exception koji nitko ne uhvati završi kao greška, a ne
kao tiho pogrešan odgovor.

**3. Model `Doctor` ima polje `active`, a `DoctorResponse` ga nema. Zašto?**

`active` je **interno stanje** koje služi serveru da odluči tko se prikazuje i tko se može rezervirati. Klijent nikad
ne dobije neaktivnog doktora (ne pojavljuje se u listi, a `/{id}` vraća 404), pa bi polje u odgovoru uvijek bilo
`true` i ne bi nosilo nikakvu informaciju.

Općenito: DTO sadrži ono što klijent treba, a ne sve što model ima. Svako polje u API-ju je obećanje koje se kasnije
teško mijenja, a interna polja bi mogla otkriti stvari koje klijent ne treba znati.

**4. U bonus testu si napravio `DoctorService` bez Springa. Što ti je to omogućilo, i što bi se dogodilo da je logika
ostala u kontroleru?**

Servis je obična Kotlin klasa kojoj ovisnost (`DoctorRepository`) daješ kroz konstruktor. Zato ga u testu napraviš s
`DoctorService(DoctorRepository())`: nema pokretanja Springa, nema Tomcata, nema HTTP-a. Test traje milisekunde i
testira točno pravilo, a ne cijelu aplikaciju.

Da je logika ostala u kontroleru, za test pravila bi morao:
- pokrenuti Spring web sloj (`@WebMvcTest`, M11) ili cijelu aplikaciju;
- slati HTTP request i parsirati JSON odgovor;
- provjeravati statusne kodove umjesto da direktno provjeriš rezultat.

To je sporije i krhkije: test pada i kad se promijeni format JSON-a, iako je pravilo i dalje ispravno.

Ovo je ista ideja kao kad na Androidu testiraš `UseCase` bez emulatora. Spec traži upravo to za sva pravila (R-01 do
R-08): "tested without Spring and without a database".
