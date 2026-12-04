# M12: Validacija

## Teorija

### Tri sloja validacije (spec §8)

| Sloj | Što radi | Primjer u projektu |
|---|---|---|
| **Rub (DTO i parametri)** | odbija neispravan ulaz prije nego što dođe do logike | `size` između 1 i 100, `note` najviše 500 znakova |
| **Domena** | provodi poslovna pravila | `DateWindow`, `AppointmentRules`, `Oib` |
| **Baza** | garantira ono što se mora vrijediti uvijek | `NOT NULL`, `CHECK`, foreign keyevi, unique indeksi |

Spec: *"All three layers exist on purpose; none replaces the others."* Rub daje klijentu brz i precizan odgovor,
domena čuva pravila, a baza je zadnja garancija ako nešto prođe kroz prva dva sloja.

### Bean Validation

Standard (Jakarta Validation) za opisivanje pravila **anotacijama**. Implementacija je Hibernate Validator, a u Spring
Boot ga donosi `spring-boot-starter-validation`.

| Anotacija | Značenje |
|---|---|
| `@NotNull` | vrijednost ne smije biti `null` |
| `@Positive` | broj > 0 |
| `@Min(0)`, `@Max(100)` | granice broja |
| `@Size(max = 500)` | duljina teksta ili kolekcije |
| `@NotBlank` | tekst nije prazan ni samo razmaci |

### Validacija parametara kontrolera (Spring 6.1+)

```kotlin
@GetMapping
fun getAppointments(
    @RequestParam @Min(0) page: Int = 0,
    @RequestParam @Min(1) @Max(100) size: Int = 50,
): PageResponse<AppointmentResponse>
```

Od Spring 6.1 kontroler **sam** provjeri ograničenja na parametrima, bez dodatne anotacije. Ako nešto ne prođe, Spring
baci `HandlerMethodValidationException`, a `ResponseEntityExceptionHandler` od M11 ga pretvori u 400. Za
`page=-1` se tako dobije 400 umjesto dosadašnjeg 500.

**Zašto ne `@Validated` na klasi:** spec spominje `@Validated`, ali to je stari način (prije Spring 6.1). On radi preko
proxyja i baca `ConstraintViolationException`, koji `ResponseEntityExceptionHandler` ne zna obraditi, pa bi greška
završila kao 500. Ugrađena validacija radi bolje i bez toga. Vrijedi zapisati u `SOLUTION.md`.

### Validacija tijela requesta (za M13)

```kotlin
@PostMapping
fun book(@Valid @RequestBody request: BookAppointmentRequest): ...
```

`@Valid` kaže Springu da validira objekt nakon što ga Jackson napravi iz JSON-a. Ako ne prođe, Spring baci
`MethodArgumentNotValidException` (opet 400 kroz `ResponseEntityExceptionHandler`).

### Kotlin: na što se anotacija odnosi

U Kotlinu je `val note: String?` u konstruktoru istovremeno **parametar**, **property** i **polje**. Bean Validation
čita anotacije s polja ili gettera. Zato stariji tutoriali pišu `@field:Size(max = 500)`.

U `build.gradle.kts` imamo `-Xannotation-default-target=param-property`. Uz taj flag anotacija na parametru
konstruktora automatski vrijedi i za polje, pa je `@Size(max = 500)` dovoljan. Provjereno testom.

### Nullable tip za obavezno polje

```kotlin
data class BookAppointmentRequest(
    @NotNull @Positive val slotId: Long?,   // Long?, iako je obavezan
    ...
)
```

Zašto `Long?`, kad `slotId` mora postojati?
- S `Long` (ne-nullable), kad klijent ne pošalje `slotId`, **Jackson** pukne već pri stvaranju objekta, jer Kotlin ne
  dopušta `null`. Klijent dobije općenit "neispravan JSON", bez imena polja.
- S `Long?` i `@NotNull` objekt nastane, a **validacija** kaže točno što fali:
  `{"field": "slotId", "message": "must not be null"}`.

Spec traži *"a precise, consistent error"*. Nakon validacije servis zna da `slotId` nije `null`.

### Normalizacija prije validacije (`note`)

Spec: *"`note` trimmed, blank → `null`, before validation of length."*

```kotlin
class BookAppointmentRequest(
    @NotNull @Positive val slotId: Long?,
    note: String?,                                    // samo parametar, nije property
) {
    @Size(max = 500)
    @NoControlChars
    val note: String? = note?.trim()?.ifBlank { null } // property s normaliziranom vrijednošću
}
```

Jackson preda sirovi `note` u konstruktor, a property spremi već normaliziranu vrijednost. Validacija gleda property,
pa se duljina provjerava **nakon** trimanja: 498 znakova s razmacima okolo prolazi, a `"   "` postaje `null`.

Ovo je obična `class`, ne `data class`, jer `data class` zahtijeva da svi parametri konstruktora budu propertyji.

### Vlastito ograničenje: `@NoControlChars`

Spec: `note` ne smije sadržavati kontrolne znakove osim prijeloma retka. Kontrolni znakovi (npr. `\u0000`, `\u001B`)
su nevidljivi, ali mogu pokvariti logove, terminale ili prikaz u aplikaciji.

Vlastito ograničenje ima dva dijela:

```kotlin
@Target(AnnotationTarget.FIELD, AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
@Constraint(validatedBy = [NoControlCharsValidator::class])
annotation class NoControlChars(
    val message: String = "must not contain control characters",
    val groups: Array<KClass<*>> = [],
    val payload: Array<KClass<out Payload>> = [],
)

class NoControlCharsValidator : ConstraintValidator<NoControlChars, String?> {
    override fun isValid(value: String?, context: ConstraintValidatorContext): Boolean =
        value == null || value.none { it.isISOControl() && it != '\n' && it != '\r' }
}
```

- `message`, `groups` i `payload` su obavezni dijelovi svake Bean Validation anotacije, čak i kad ih ne koristiš.
- `null` je **valjan**. Je li polje obavezno, odlučuje `@NotNull`, a ne ovo ograničenje. Svako ograničenje provjerava
  jednu stvar.

### Lista `errors` u odgovoru

Spec za validacijske greške traži listu grešaka po polju:

```json
{
  "code": "VALIDATION_FAILED",
  "errors": [
    { "field": "page", "message": "must be greater than or equal to 0" },
    { "field": "size", "message": "must be less than or equal to 100" }
  ]
}
```

`GlobalExceptionHandler.handleExceptionInternal` već prima sve te exceptione. Dodamo funkciju koja iz njih izvuče
greške po polju:

| Exception | Odakle `field` i `message` |
|---|---|
| `HandlerMethodValidationException` (parametri) | `parameterValidationResults` → ime parametra, poruka |
| `MethodArgumentNotValidException` (tijelo) | `bindingResult.fieldErrors` → ime polja, poruka |
| `MethodArgumentTypeMismatchException` (`?scope=soon`) | ime parametra, "has an invalid value" |

### Strogi JSON

Spec: nepoznata polja u JSON-u se odbijaju s 400 (`FAIL_ON_UNKNOWN_PROPERTIES = true`). Spring Boot to po defaultu
isključuje (nepoznata polja se tiho ignoriraju), pa ga treba uključiti:

```properties
spring.jackson.deserialization.fail-on-unknown-properties=true
```

Zašto: ako aplikacija pošalje `{"slotID": 5}` (krivo napisano), bez ove postavke server bi ignorirao `slotID`, a
`slotId` bi bio `null`. Sa strogim JSON-om odmah je jasno da polje ne postoji. Ovo ćemo stvarno isprobati u M13, kad
dođe prvi `POST`.

## Zadatak

1. **Ovisnost:** `implementation("org.springframework.boot:spring-boot-starter-validation")`, pa Gradle sync.
2. **Parametri kontrolera:**
   - `AppointmentController`: `page` s `@Min(0)`, `size` s `@Min(1) @Max(100)`;
   - `DoctorController`: `specialty` s `@Size(max = 80)` (spec, `GET /doctors`).
3. **`GlobalExceptionHandler`:** privatna funkcija `fieldErrors(ex: Exception): List<Map<String, String>>?` za tri
   exceptiona iz tablice. U `handleExceptionInternal`, ako ima grešaka, dodaj ih kao `errors`. `detail` neka bude
   `"Request has invalid fields."`.
4. **`common/validation/NoControlChars.kt`:** anotacija i validator iz teorije.
5. **`appointment/dto/BookAppointmentRequest.kt`:** `slotId` (`@NotNull @Positive`, tip `Long?`) i `note`
   (normalizacija, `@Size(max = 500)`, `@NoControlChars`). Koristi ga tek M13, ali pravila su dio ovog modula.
6. **`application.properties`:** `spring.jackson.deserialization.fail-on-unknown-properties=true`.
7. **Unit testovi** (bez Springa, s `Validation.buildDefaultValidatorFactory().validator`):
   - `NoControlCharsValidatorTest`: običan tekst prolazi, `\n` i `\r\n` prolaze, `\u0000` i `\t` ne prolaze, `null` prolazi;
   - `BookAppointmentRequestTest`: `"  tekst  "` postaje `"tekst"`; `"   "` postaje `null`; 500 znakova s razmacima
     okolo prolazi, 501 ne; bez `slotId` greška je na `slotId`; `slotId = 0` ne prolazi.
8. **`AppointmentControllerTest`** (`@WebMvcTest`, mock `AppointmentService` i `CurrentPatientProvider`):
   - `page=-1` → 400, `errors[0].field = page`;
   - `size=101` → 400, `errors[0].field = size`;
   - `page=-1&size=0` → dvije greške;
   - `scope=soon` → 400, `errors[0].field = scope`.
9. **Provjera:** u `http/errors.http` i `http/appointments.http` `page=-1` i `size=0` sad vraćaju **400** s listom
   `errors`. Ažuriraj naslove tih zahtjeva.

## Pitanja i odgovori

**1. Zašto tri sloja validacije, kad bi jedan mogao biti dovoljan?**

Svaki sloj hvata drugu vrstu problema, i nijedan ne može zamijeniti ostale:

| Sloj | Hvata | Ne može |
|---|---|---|
| **Rub** (Bean Validation) | loš **oblik** ulaza: `size=500`, bilješka od 600 znakova, nedostaje `slotId` | znati je li slot slobodan ili u budućnosti, jer to traži podatke iz baze |
| **Domena** (rule klase) | **poslovna** pravila: slot u prošlosti, neaktivan doktor, termin se ne može otkazati | spriječiti dva istovremena requesta (race condition) |
| **Baza** (ograničenja) | ono što **mora** vrijediti uvijek, čak i uz bug ili istovremene requestove: dva termina za isti slot, `NULL` gdje ne smije | dati klijentu lijepu poruku s imenom polja (vrati samo grešku ograničenja) |

Kad bi postojala samo baza, klijent bi za svaku grešku dobio općeniti 500 ili 409 bez objašnjenja. Kad bi postojao
samo rub, poslovna pravila i istovremeni requestovi bi prošli. Spec: *"Validate at the edge, enforce invariants in the
domain, guarantee them in the database."*

**2. Zašto je `slotId` tipa `Long?` s `@NotNull`, a ne samo `Long`?**

Zato da klijent dobije **točnu** grešku kad polje nedostaje.

Request prolazi kroz dva koraka: **①** Jackson napravi objekt iz JSON-a, **②** validacija ga provjeri.

- S `val slotId: Long` (ne-nullable): kad klijent ne pošalje `slotId`, Jackson ne može napraviti objekt (nema
  vrijednosti, a `null` nije dozvoljen). Puca već u koraku ①, validacija se nikad ne izvrši, a klijent dobije općenit
  "neispravan JSON" bez imena polja.
- S `@NotNull val slotId: Long?`: objekt nastane sa `slotId = null`, a validacija u koraku ② prijavi
  `{"field": "slotId", "message": "must not be null"}`.

`Long?` ne znači "`null` je poslovno dozvoljen", nego "objekt može postojati i kad podatak fali, da bi ga validacija
mogla prijaviti". `@NotNull` je pravo pravilo. Nakon validacije servis zna da je `slotId` popunjen
(`requireNotNull(request.slotId)` ne može pasti).

Alternativa `val slotId: Long = 0` bi dala zbunjujuću poruku "must be greater than 0" za polje koje klijent uopće
nije poslao. Test `missing slotId is reported on slotId` provjerava ispravno ponašanje.

**3. Zašto se `note` normalizira prije provjere duljine, i kako to postižemo u Kotlinu?**

Spec kaže: *"`note` trimmed, blank → `null`, before validation of length"*, i *"max 500 characters after
trimming"*. Pravilo je o **stvarnom sadržaju** bilješke. Razmaci okolo nisu sadržaj, pa ne smiju utjecati ni na
duljinu ni na to postoji li bilješka:
- `"   "` nije bilješka, nego `null`;
- 500 znakova teksta s razmacima okolo je ispravna bilješka od 500 znakova.

Da se duljina provjerava prije trimanja, klijent bi dobio grešku za bilješku koja je zapravo dovoljno kratka.

**Kako u Kotlinu:** parametar konstruktora i property imaju isto ime, ali su različite stvari:
```kotlin
class BookAppointmentRequest(
    ...,
    note: String?,                                      // parametar: sirova vrijednost iz JSON-a
) {
    @Size(max = 500) @NoControlChars
    val note: String? = note?.trim()?.ifBlank { null }  // property: normalizirana vrijednost
}
```
Jackson preda sirovi tekst u konstruktor, a property spremi normaliziranu vrijednost. Anotacije su na propertyju, pa
validacija gleda **normaliziranu** vrijednost. Test `note of 500 characters with surrounding spaces is valid` to
dokazuje.

To je obična `class`, ne `data class`, jer `data class` traži da svaki parametar bude property, a ovdje sirovi `note`
namjerno nije dostupan izvana.

**4. Zašto `@NoControlChars` vraća `true` za `null`?**

Svako ograničenje provjerava **jednu** stvar:
- `@NoControlChars`: "ako tekst postoji, ne smije imati kontrolne znakove";
- `@NotNull`: "vrijednost mora postojati".

Kad bi `@NoControlChars` odbijao `null`, istovremeno bi provodio dva pravila. Tada ga ne bi mogli staviti na
**opcionalno** polje. `note` je opcionalan (spec: *"`note` optional"*), ali kad postoji, ne smije imati kontrolne
znakove. S `null` kao valjanim, `@NoControlChars` radi na opcionalnim poljima, a obavezna polja dobiju još `@NotNull`.

Isto rade i sva ugrađena ograničenja: `@Size`, `@Positive`, `@Pattern`... sva vraćaju "valjano" za `null`. Vlastito
ograničenje se ponaša jednako, pa nema iznenađenja kad se kombinira s ostalima.

**5. Zašto ne koristimo `@Validated` na kontroleru, iako ga spec spominje?**

`@Validated` na klasi je **stariji** način (prije Spring 6.1). On radi preko proxyja (kao `@Transactional`) i za
neispravan parametar baci `ConstraintViolationException`. Taj exception `ResponseEntityExceptionHandler` ne zna
obraditi, pa bi završio u našem handleru za `Exception` kao **500 `INTERNAL_ERROR`**, iako je greška klijentova.
Morali bismo pisati poseban handler za njega.

Od **Spring 6.1** kontroler validira parametre **sam**: kad vidi ograničenje (`@Min`, `@Max`, `@Size`) na parametru
metode, provjeri ga prije poziva i za grešku baci `HandlerMethodValidationException`. Taj exception
`ResponseEntityExceptionHandler` zna obraditi, pa ispravno postane 400, a mi iz njega izvučemo listu `errors`.

Spec spominje `@Validated` jer je pisan za općenitiji slučaj. Cilj speca (*"`@Validated` on controllers for query
params"*) je validacija parametara, a to ugrađena validacija postiže bolje. Ovo odstupanje od speca vrijedi
obrazložiti u `SOLUTION.md`.

**6. Što bi se dogodilo s `{"slotID": 5001}` bez `fail-on-unknown-properties=true`?**

Bez `fail-on-unknown-properties=true` Jackson **tiho ignorira** polja koja ne postoje u DTO-u:
- `slotID` (veliko `D`) ne odgovara polju `slotId`, pa bude zanemaren;
- `slotId` uopće nije poslan, pa ostane `null`;
- validacija vrati `{"field": "slotId", "message": "must not be null"}`.

Klijent je *poslao* id slota, a dobije poruku da ga nije poslao. Developer Android aplikacije bi dugo tražio grešku.
Još je gore kad je krivo napisano **opcionalno** polje, npr. `{"slotId": 5001, "nota": "..."}`: request prođe s
`note = null`, a bilješka se tiho izgubi.

Sa strogim JSON-om odgovor je odmah **400**, jer `slotID` ne postoji. Isto vrijedi kad aplikacija nakon promjene
ugovora i dalje šalje staro polje (npr. `doctorId` iz starog `BookAppointmentRequestDto`). Problem se otkrije odmah,
umjesto da se podaci tiho pogrešno obrade.

Stvarno ćemo to isprobati u M13, kad dođe prvi `POST` endpoint.
