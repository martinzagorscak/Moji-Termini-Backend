# M11: Obrada grešaka (ProblemDetail)

## Teorija

### Problem: svaka greška izgleda drugačije

Do sada su greške izgledale ovako:

```json
{"timestamp":"2026-11-24T02:10:18Z","status":404,"error":"Not Found","path":"/api/v1/doctors/999"}
```

To je Springov default format. Android aplikacija iz njega ne može pouzdano znati **što** je pošlo krivo: je li 404
zato što doktor ne postoji ili zato što ruta ne postoji? Je li 409 zauzet slot ili zauzet pacijent? Spec zato traži
jedinstveni format za **svaku** grešku.

### RFC 9457 Problem Details

Standardni JSON format za greške HTTP API-ja. Spring ga ima ugrađenog kao klasu `ProblemDetail`.

```json
{
  "type": "https://moji-termini.example/problems/doctor-not-found",
  "title": "Doctor not found",
  "status": 404,
  "detail": "Doctor 999 was not found.",
  "instance": "/api/v1/doctors/999",
  "code": "DOCTOR_NOT_FOUND",
  "requestId": null
}
```

| Polje | Značenje |
|---|---|
| `type` | URI koji identificira vrstu problema (ne mora biti stvarna stranica) |
| `title` | kratak, stalan opis vrste problema |
| `status` | HTTP status, isti kao u odgovoru |
| `detail` | opis **ovog konkretnog** slučaja, za developere. Spec: aplikacija ga nikad ne prikazuje korisniku |
| `instance` | putanja requesta koji je pao |
| `code` | **extension iz speca**: stabilan kod koji aplikacija pretvara u poruku na hrvatskom |
| `requestId` | **extension iz speca**: id requesta za traženje u logovima. Zasad `null`, puni se u M21 |

`code` je ključno polje: `status` kaže *vrstu* greške (404), a `code` kaže *točno što* (`DOCTOR_NOT_FOUND`).
Aplikacija se oslanja na `code`, a ne na tekst u `detail`, jer se tekst smije mijenjati, a kod ne.

### `ErrorCode`: svi kodovi na jednom mjestu

```kotlin
enum class ErrorCode(val status: HttpStatus, val title: String) {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),
    DOCTOR_NOT_FOUND(HttpStatus.NOT_FOUND, "Doctor not found"),
    ...
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error");

    val type: String get() = "https://moji-termini.example/problems/" + name.lowercase().replace('_', '-')
}
```

Svaki kod zna svoj HTTP status i naslov. Tablica kodova iz speca (§6, *Errors*) postaje jedan enum, pa je nemoguće
"izmisliti" kod ili mu dati krivi status.

### `ApiException`: exceptioni koji znaju svoj kod

```kotlin
abstract class ApiException(val code: ErrorCode, detail: String) : RuntimeException(detail)

class DoctorNotFoundException(id: Long) : ApiException(ErrorCode.DOCTOR_NOT_FOUND, "Doctor $id was not found.")
```

Servis i dalje samo baci exception s poslovnim značenjem (M3). Razlika je što exception sad nosi `ErrorCode`, pa
`@ResponseStatus` više nije potreban.

### `@RestControllerAdvice`: jedno mjesto za sve greške

```kotlin
@RestControllerAdvice
class GlobalExceptionHandler : ResponseEntityExceptionHandler() {

    @ExceptionHandler(ApiException::class)
    fun handleApiException(ex: ApiException, request: HttpServletRequest): ResponseEntity<ProblemDetail> = ...

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(ex: Exception, request: HttpServletRequest): ResponseEntity<ProblemDetail> = ...
}
```

- **`@RestControllerAdvice`** je bean koji Spring pozove kad exception izleti iz **bilo kojeg** kontrolera.
- **`@ExceptionHandler(X::class)`** kaže koju vrstu exceptiona metoda obrađuje. Spring bira **najspecifičniji**
  handler: `DoctorNotFoundException` ide u handler za `ApiException`, a nepoznati `NullPointerException` u onaj za
  `Exception`.
- To je ono što smo u M3 nazvali "rub aplikacije": servis kaže **što** se dogodilo, advice odlučuje **kako** to izgleda
  u HTTP-u.

### Springove vlastite greške: `ResponseEntityExceptionHandler`

Neke greške ne baca tvoj kod nego sam Spring, prije nego što se kontroler uopće pozove:

| Situacija | Springov exception | Status |
|---|---|---|
| `/doctors/abc`, `?scope=soon` (krivi tip parametra) | `MethodArgumentTypeMismatchException` | 400 |
| nepostojeća ruta (`/api/v1/nepostoji`) | `NoResourceFoundException` | 404 |
| krivi HTTP method (`DELETE /doctors/1`) | `HttpRequestMethodNotSupportedException` | 405 |
| neispravan JSON (M12, M13) | `HttpMessageNotReadableException` | 400 |

`ResponseEntityExceptionHandler` je Springova bazna klasa koja već zna obraditi sve te exceptione i vratiti
`ProblemDetail`. Kad je naslijediš, nadjačaš samo jednu metodu, `handleExceptionInternal`, kroz koju prolaze sve
Springove greške, i tamo dodaš `code` i `requestId` prema statusu:

| Status | `code` |
|---|---|
| 400 | `VALIDATION_FAILED` |
| 404 | `NOT_FOUND` |
| 405 | `METHOD_NOT_ALLOWED` |

`NOT_FOUND` (za nepostojeću rutu) nije u tablici iz speca, ali spec traži da i nepoznate rute imaju isti format.
Ovo je mali dodatak koji vrijedi spomenuti u `SOLUTION.md`.

### 500: nikad ne otkrivaj unutrašnjost

Spec: *"`INTERNAL_ERROR` ... Generic message only. No exception text, class names, SQL or stack trace."*

```kotlin
@ExceptionHandler(Exception::class)
fun handleUnexpected(ex: Exception, request: HttpServletRequest): ResponseEntity<ProblemDetail> {
    log.error("Unexpected error on {} {}", request.method, request.requestURI, ex)   // cijeli stack trace u LOG
    return problem(ErrorCode.INTERNAL_ERROR, "An unexpected error occurred.", ...)    // klijentu samo ovo
}
```

Klijent dobije generičnu poruku, a developer u logu vidi sve. Poruka exceptiona može sadržavati SQL, imena tablica
ili osobne podatke, pa nikad ne ide van.

Uz to, u `application.properties` (spec §7):
```properties
spring.web.error.include-stacktrace=never
spring.web.error.include-message=never
```

**Boot 4:** ove postavke su preimenovane. Stara imena (`server.error.include-stacktrace`, `server.error.include-message`),
koja ćeš naći u većini tutoriala, u Boot 4 su označena kao zastarjela s razinom `error`, odnosno **više ne rade**.
To je druga linija obrane za greške koje ne prođu kroz advice.

### `@WebMvcTest`: test samo web sloja

```kotlin
@WebMvcTest(DoctorController::class)
class DoctorControllerTest(@Autowired private val mockMvc: MockMvc) {

    @MockitoBean
    private lateinit var doctorService: DoctorService

    @Test
    fun `unknown doctor returns problem details`() {
        given(doctorService.getDoctor(999L, null, null)).willThrow(DoctorNotFoundException(999L))

        mockMvc.get("/api/v1/doctors/999").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("DOCTOR_NOT_FOUND") }
        }
    }
}
```

- **`@WebMvcTest`** podigne samo web sloj: kontroler, advice, Jackson i convertere. Bez baze, bez servisa, bez
  repozitorija. Brži je od `@SpringBootTest`, a provjerava upravo ono što ovaj modul mijenja: oblik HTTP odgovora.
- **`MockMvc`** šalje "lažne" HTTP requestove bez pravog servera.
- **`@MockitoBean`** zamijeni pravi `DoctorService` mockom, pa test sam kaže što servis vraća ili baca.

**Boot 4:** test slice anotacije su premještene u zasebne module. Za `@WebMvcTest` treba
`testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")`, a import je
`org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`. Stariji tutoriali koriste
`org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest`.

## Zadatak

1. **`common/error/ErrorCode.kt`:** sve kodove iz tablice u specu (§6, *Errors*) plus `NOT_FOUND`, svaki sa
   statusom i naslovom, te `type` kao u teoriji. Za 422 koristi `HttpStatus.UNPROCESSABLE_CONTENT`.
2. **`common/error/ApiException.kt`:** apstraktna bazna klasa s `code` i `detail`.
3. **Prepravi postojeće exceptione** da nasljeđuju `ApiException` i makni `@ResponseStatus`:
   - `DoctorNotFoundException` → `DOCTOR_NOT_FOUND`;
   - `AppointmentNotFoundException` → `APPOINTMENT_NOT_FOUND`;
   - `InvalidDateWindowException` → `VALIDATION_FAILED`.
4. **`common/error/GlobalExceptionHandler.kt`:** `@RestControllerAdvice`, nasljeđuje `ResponseEntityExceptionHandler`:
   - handler za `ApiException`;
   - handler za `Exception` (500, generička poruka, stack trace samo u log);
   - nadjačani `handleExceptionInternal` za Springove greške (400, 404, 405);
   - zajednička privatna funkcija koja gradi `ProblemDetail` s `type`, `title`, `status`, `detail`, `instance`,
     `code` i `requestId` (zasad `null`).
5. **`application.properties`:** `spring.web.error.include-stacktrace=never` i `spring.web.error.include-message=never`.
6. **Provjera** (`http/errors.http`), za svaki poziv pogledaj cijeli JSON:
   - `GET /doctors/999` i `/doctors/4` (neaktivan) → 404 `DOCTOR_NOT_FOUND`;
   - `GET /me/appointments/6` (Markov) → 404 `APPOINTMENT_NOT_FOUND`;
   - `GET /doctors?from=<jučer>` → 400 `VALIDATION_FAILED`, `detail` kaže koje pravilo;
   - `GET /doctors/abc`, `?scope=soon` → 400 `VALIDATION_FAILED`;
   - `GET /api/v1/nepostoji` → 404 `NOT_FOUND`;
   - `DELETE /doctors/1` → 405 `METHOD_NOT_ALLOWED` (pogledaj i header `Allow`);
   - `GET /me/appointments?page=-1` → sad **500 `INTERNAL_ERROR`** u novom formatu, bez ikakvih detalja. U logu
     pronađi stack trace. Pravi 400 dolazi u M12.
7. **`DoctorControllerTest`** (`@WebMvcTest`):
   - dodaj `spring-boot-starter-webmvc-test` u `build.gradle.kts` i napravi Gradle sync;
   - nepoznat doktor → 404, `code = DOCTOR_NOT_FOUND`, `type`, `title`, `status`, `instance`;
   - `/doctors/abc` → 400, `code = VALIDATION_FAILED`;
   - servis baci `RuntimeException("SELECT * FROM secret")` → 500, `code = INTERNAL_ERROR`, a odgovor **ne sadrži**
     `SELECT`.

## Pitanja i odgovori

**1. Zašto aplikacija treba `code`, kad već ima HTTP status?**

HTTP status kaže samo **vrstu** greške, a ista vrsta može imati više uzroka koje aplikacija mora razlikovati:

| Status | Mogući uzroci |
|---|---|
| 404 | `DOCTOR_NOT_FOUND`, `APPOINTMENT_NOT_FOUND`, `NOT_FOUND` (kriva ruta) |
| 409 | `SLOT_TAKEN`, `PATIENT_BUSY`, `APPOINTMENT_NOT_CANCELLABLE`, `IDEMPOTENCY_KEY_REUSED` |
| 422 | `SLOT_NOT_OFFERED`, `DOCTOR_UNAVAILABLE`, `SLOT_IN_PAST` |

Za korisnika su to različite poruke i različite akcije. Kod `SLOT_TAKEN` aplikacija ponudi drugi termin, a kod
`PATIENT_BUSY` kaže "već imate termin u to vrijeme". Samo iz 409 to ne bi mogla znati.

`code` je **stabilan ugovor**: aplikacija ima tablicu "kod → poruka na hrvatskom" i mapira kodove na svoje
`BookingProblem` vrijednosti (spec, Dodatak A). Tekst u `detail` se smije mijenjati, kod ne.

**2. Koja je razlika između `title` i `detail`, i zašto aplikacija ne smije prikazivati `detail` korisniku?**

- **`title`** je kratak, **stalan** opis **vrste** problema. Isti je za svaku pojavu istog koda: svaki
  `DOCTOR_NOT_FOUND` ima `title` "Doctor not found".
- **`detail`** opisuje **ovaj konkretni slučaj**: "Doctor 999 was not found.", "from must not be before today",
  "Failed to convert 'id' with value: 'abc'".

Aplikacija ne smije prikazivati `detail` korisniku jer:
- je **namijenjen developerima**, na engleskom i tehnički ("Failed to convert 'id'..."). Korisnik treba poruku na
  hrvatskom, prilagođenu situaciji;
- **nije ugovor**: tekst se smije promijeniti u bilo kojoj verziji servera, pa bi se aplikacija koja ga prikazuje
  ili parsira tiho pokvarila;
- neke poruke dolaze od Springa, a ne od nas, pa ne kontroliramo njihov sadržaj.

Spec: *"the app maps codes to Croatian messages; never show `detail` to the user"*. Aplikacija koristi `code` za
odluku i poruku, a `detail` je koristan u logu aplikacije ili kod debugiranja.

**3. Zašto exceptioni nose `ErrorCode`, umjesto da advice ima `if` za svaki exception?**

Alternativa bi bio advice s `if` ili `when` za svaki exception:
```kotlin
when (ex) {
    is DoctorNotFoundException -> ... DOCTOR_NOT_FOUND, 404
    is AppointmentNotFoundException -> ... APPOINTMENT_NOT_FOUND, 404
    is InvalidDateWindowException -> ... VALIDATION_FAILED, 400
    ...
}
```

Problemi s tim:
- **svaki novi exception traži promjenu advicea.** U M13 i M14 dolazi još šest kodova, pa bi advice rastao i postao
  mjesto koje zna za sve feature pakete. Lako se zaboravi dodati granu, a zaboravljeni exception tiho postane 500;
- **znanje je razdvojeno:** exception je u jednom paketu, a njegov status i kod u drugom.

Kad exception **sam nosi** `ErrorCode`, advice ima **jedan** handler za sve (`ApiException`) i ne zna za
pojedinačne exceptione. Novi exception je jedan red (`class SlotTakenException : ApiException(SLOT_TAKEN, ...)`), a
advice se ne mijenja. To je princip "otvoreno za proširenje, zatvoreno za izmjenu".

**4. Zašto `GlobalExceptionHandler` nasljeđuje `ResponseEntityExceptionHandler`? Što bi se dogodilo s `/doctors/abc` bez
toga?**

Neke greške ne baca naš kod nego **Spring**, prije nego što pozove kontroler: krivi tip parametra
(`/doctors/abc`), nepostojeća ruta, krivi HTTP method, neispravan JSON (M12). Svaka ima svoj Springov exception
(`MethodArgumentTypeMismatchException`, `NoResourceFoundException`, `HttpRequestMethodNotSupportedException`...).

`ResponseEntityExceptionHandler` već zna obraditi **sve** te exceptione: za svaki odredi ispravan status (400, 404,
405...), zadrži bitne headere (npr. `Allow: GET` kod 405) i napravi `ProblemDetail`. Kad ga naslijedimo, dovoljno je
nadjačati **jednu** metodu, `handleExceptionInternal`, kroz koju svi prolaze, i tamo dodati `code` i `requestId`.

Bez nasljeđivanja, `/doctors/abc` bi završio u našem handleru za `Exception` i vratio **500 `INTERNAL_ERROR`**, iako je
greška klijentova i ispravan odgovor je 400. Alternativa bi bila ručno napisati handler za svaki Springov exception,
s rizikom da neki zaboravimo ili mu damo krivi status.

U testu `id that is not a number returns 400 validation failed` vidi se da to radi: servis se uopće ne poziva, a
odgovor je 400 s `VALIDATION_FAILED`.

**5. Zašto 500 vraća generičnu poruku, a ne poruku exceptiona? Gdje developer onda vidi što se dogodilo?**

Poruka neočekivanog exceptiona je **nepredvidljiva** i može sadržavati bilo što: SQL upit s imenima tablica
(`could not execute statement; SQL [insert into appointment ...]`), imena klasa i paketa, putanje datoteka, pa i
osobne podatke iz vrijednosti koje su bile u upitu. Sve to napadaču otkriva kako je sustav građen. Kod zdravstvenih
podataka to može biti i curenje osobnih podataka.

Zato klijent dobije samo `"An unexpected error occurred."` i `code: INTERNAL_ERROR`. Test
`unexpected error returns a generic 500 without internal details` to provjerava: servis baci exception s porukom
`SELECT * FROM secret`, a u odgovoru nema ni `SELECT` ni `RuntimeException`.

Developer vidi sve u **logu**: `handleUnexpected` zapiše `ERROR ... Unexpected error on GET /api/v1/...` s
**cijelim stack traceom**. U provjeri se tamo vidio stvarni uzrok:
`IllegalArgumentException: Page index must not be less than zero`.

U M21 će svaki odgovor i svaki red loga imati isti `requestId`. Kad korisnik prijavi grešku, iz `requestId` u
odgovoru se odmah pronađe točan stack trace u logu.

**6. Koja je razlika između `@WebMvcTest` i `@SpringBootTest`, i zašto je ovdje dovoljan prvi?**

| | `@WebMvcTest` | `@SpringBootTest` |
|---|---|---|
| Što podigne | samo web sloj: kontroler, `@RestControllerAdvice`, Jackson, convertere | **cijelu** aplikaciju: sve beanove, bazu, Flyway, seeder |
| Baza | ne treba | treba pravu bazu (zato `contextLoads` pada kad Docker ne radi) |
| Servisi | mockani (`@MockitoBean`) | pravi |
| Brzina | brzo | sporo |
| Što testira | HTTP sloj: parametre, statuse, oblik JSON-a, greške | cijeli tok, od requesta do baze |

Ovaj modul mijenja samo **kako greške izgledaju u HTTP odgovoru**. Za to ne treba baza ni prava poslovna logika:
dovoljno je reći mock servisu "baci `DoctorNotFoundException`" i provjeriti JSON. `@WebMvcTest` testira točno to,
izolirano i brzo.

`@SpringBootTest` dolazi u M16, za ono što zahtijeva cijeli sustav: rezervaciju protiv prave baze, R-09 s dva
pacijenta i test konkurentnosti. Spec traži obje vrste: web slice za *"Validation errors per field, Problem Details
shape, 401..."*, a integracijske testove za *"Full booking and cancelling flow"*.
