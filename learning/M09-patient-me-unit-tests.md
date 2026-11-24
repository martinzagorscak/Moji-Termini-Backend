# M9: Pacijent, `/me` i prvi unit testovi

## Teorija

### Value object

Value object je mala klasa koja predstavlja **vrijednost s pravilima**, a ne samo podatak. OIB je dobar primjer: nije
bilo koji `String`, nego točno 11 znamenki s ispravnom kontrolnom znamenkom.

```kotlin
val oib: String = "abc"          // kompajler je zadovoljan, a podatak je besmislen
val oib: Oib = Oib.of("abc")     // baci InvalidOibException: neispravan OIB ne može ni nastati
```

Prednosti:
- **Validacija na jednom mjestu.** Ako imaš `Oib`, znaš da je ispravan. Ne moraš ga provjeravati u svakom servisu.
- **Tipovi govore više.** `fun findByOib(oib: Oib)` ne može slučajno dobiti ime ili broj telefona.
- **Ponašanje ide uz podatak.** Maskiranje (`masked()`) i siguran `toString()` su dio klase.

Ključne odluke u dizajnu klase:
- **`private constructor`**: objekt se može napraviti samo preko `Oib.of(...)`, koji provjerava ispravnost.
- **Obična `class`, ne `data class`**: `data class` generira `copy()`, kojim bi netko mogao napraviti `Oib` s
  neispravnom vrijednošću, zaobilazeći provjeru.
- **`equals`/`hashCode` po vrijednosti**: dva `Oib` s istim brojem su jednaka.
- **`toString()` vraća maskiranu vrijednost**: ako `Oib` slučajno završi u logu (`log.info("patient {}", oib)`), u
  logu je `*********03`, a ne pravi broj. Spec: *"`Oib.toString()` returns the masked value."*

### ISO 7064 MOD 11,10

Zadnja (11.) znamenka OIB-a je **kontrolna**: izračuna se iz prvih 10. Ako je netko pogriješio pri upisu jedne
znamenke, kontrolna se više ne poklapa.

```
a = 10
za svaku od prvih 10 znamenki d:
    a = (a + d) mod 10
    ako je a == 0, a = 10
    a = (a * 2) mod 11
kontrolna = (11 - a) mod 10
OIB je ispravan ako je kontrolna == 11. znamenka
```

Primjer iz speca: `12345678903` je ispravan, `12345678901` nije.

### Osobni podaci i logovi

OIB i zdravstveni podaci su prema GDPR-u osjetljivi podaci. Spec traži da se **nikad** ne pojave u logovima. Mjesta
gdje mogu "procuriti", a da nitko nije namjerno napisao `log.info(oib)`:
- **`toString()` entiteta ili value objecta**, kad se objekt ispiše u logu ili poruci exceptiona;
- **poruka exceptiona:** `throw InvalidOibException("Invalid OIB: $raw")` bi upisao neispravan OIB u log greške. Zato
  poruka **ne sadrži vrijednost**;
- **SQL logovi s parametrima** (u dev profilu logiramo SQL, ali ne i vrijednosti parametara).

Zato `Patient` ima `toString() = "Patient(id=$id)"`: id nije osobni podatak, a ime i OIB jesu.

### `AttributeConverter`

Baza ne zna za `Oib`, nego sprema `String`. JPA converter pretvara između ta dva svijeta:

```kotlin
@Converter
class OibConverter : AttributeConverter<Oib, String> {
    override fun convertToDatabaseColumn(attribute: Oib): String = attribute.value
    override fun convertToEntityAttribute(dbData: String): Oib = Oib.of(dbData)
}
```

U entitetu: `@Convert(converter = OibConverter::class) var oib: Oib`.

**Plan za M18:** stupac se zove `oib_encrypted` jer će u M18 converter **kriptirati** OIB (AES-GCM) prije spremanja.
Zasad sprema običan tekst. Kad dođe enkripcija, mijenja se samo converter: entitet, servis i migracija ostaju isti.

Isto vrijedi za `oib_hash`: zasad je to običan SHA-256, a u M18 postaje HMAC s tajnim ključem. Običan SHA-256 od
11-znamenkastog broja je nesiguran (ima samo 10¹¹ mogućnosti, pa se sve mogu izračunati), i zato je zamjena obavezna.

### `CHAR(64)` i Hibernate validacija

Za `String` Hibernate očekuje `VARCHAR`, a `oib_hash` je `CHAR(64)`. `validate` zato javi grešku:

```
wrong column type encountered in column [oib_hash]; found [bpchar (Types#CHAR)], but expecting [varchar(255)]
```

Rješenje je reći Hibernateu točan tip:
```kotlin
@JdbcTypeCode(SqlTypes.CHAR)
@Column(length = 64)
var oibHash: String
```

### "Ja" bez logina: `CurrentPatient`

Spec: *"No endpoint takes a patient id."* Pacijent je uvijek "ja" (`/me`), a tko je "ja" određuje token (M17). Do
tada nam treba privremeno rješenje koje kasnije zamijenimo bez mijenjanja servisa:

```kotlin
data class CurrentPatient(val id: Long)        // ostaje i u M17

@Component
class CurrentPatientProvider(...) {            // privremeno: vrati prvog pacijenta iz baze
    fun get(): CurrentPatient
}
```

Servis prima `patientId: Long` i ne zna odakle dolazi. U M17 kontroler dobiva `CurrentPatient` iz Spring Securityja, a
`CurrentPatientProvider` se briše. Servis se ne mijenja.

### Unit testovi bez Springa

`Oib` je obična Kotlin klasa, pa se testira obično: napraviš objekt, pozoveš metodu, provjeriš rezultat. Bez
`@SpringBootTest`, bez baze, za nekoliko milisekundi.

Kotlin dopušta imena testova s razmacima u backtickovima, pa test čita kao rečenica:
```kotlin
@Test
fun `rejects OIB with wrong check digit`() { ... }
```

## Zadatak

1. **Migracija `V2__patient.sql`:** tablica `patient` točno iz `SPEC.md` (§5).
2. **Paket `patient/`**, s istom strukturom podpaketa kao `doctor/`:
   ```
   patient/
   ├── PatientController.kt     GET /api/v1/me
   ├── PatientService.kt        getProfile(patientId: Long): MeResponse, read-only transakcija
   ├── Oib.kt                   value object (privatni konstruktor, of, isValid, masked, toString, equals/hashCode)
   ├── OibConverter.kt
   ├── OibHash.kt               object OibHash { fun of(oib: Oib): String }, SHA-256 u hex zapisu
   ├── entity/Patient.kt
   ├── repository/PatientRepository.kt
   ├── exception/InvalidOibException.kt
   └── dto/MeResponse.kt        name, oibMasked
   ```
   - `Oib` je u korijenu paketa jer je to pravilo (kao `DateWindow`), a ne entitet.
   - `OibHash`: `MessageDigest.getInstance("SHA-256").digest(oib.value.toByteArray()).toHexString()`.
   - `Patient`: `name`, `oib: Oib` (converter, stupac `oib_encrypted`), `oibHash` (`CHAR(64)`, default
     `OibHash.of(oib)`) i `toString()` bez osobnih podataka.
   - `PatientRepository` s `findFirstByOrderByIdAsc(): Patient?`.
   - `InvalidOibException`: poruka **bez** vrijednosti OIB-a.
3. **Paket `security/`:** `CurrentPatient.kt` i privremeni `CurrentPatientProvider.kt`.
4. **Seeder:**
   - ubaci pacijenticu **Ivana Horvat**, OIB `12345678903`;
   - provjeru `clinicRepository.count() > 0` zamijeni s `patientRepository.count() > 0` (spec: *"runs once when the
     patient table is empty"*);
   - postojeća baza ima klinike, ali nema pacijenta, pa bi seeder ubacio duple klinike. Zato:
     `docker compose down -v` + `up -d`.
5. **`OibTest`:** ispravan OIB, kriva kontrolna znamenka, 10 znamenki, slovo umjesto znamenke, maskiranje,
   `toString()` je maskiran, jednakost dvaju `Oib`-a s istim brojem.
6. **Provjera:**
   - `GET /api/v1/me` vraća `{"name":"Ivana Horvat","oibMasked":"*********03"}` (dodaj u `http/me.http`);
   - u bazi: `select name, oib_encrypted, length(oib_hash) from patient;`;
   - u logu pri pokretanju nigdje nema `12345678903`.
7. **Eksperimenti:**
   - Privremeno makni `@JdbcTypeCode(SqlTypes.CHAR)` i pokreni aplikaciju. Pročitaj grešku. Vrati.
   - U testu ispiši `println(Oib.of("12345678903"))`. Što se ispiše?

## Pitanja i odgovori

**1. Što je value object i zašto `Oib` umjesto `String`?**

**Value object** je mala klasa koja predstavlja *vrijednost s pravilima*. Definira je njezin sadržaj, a ne identitet:
dva `Oib`-a s istim znamenkama su ista stvar. Za razliku od entiteta, nema id i ne mijenja se.

`Oib` umjesto `String` jer:
- **neispravan OIB ne može ni nastati.** `Oib.of("12345678901")` baci exception, pa svaki `Oib` u sustavu je
  sigurno ispravan. Servisi ga više ne moraju provjeravati;
- **tip nosi značenje.** Funkcija `fun findByOib(oib: Oib)` ne može slučajno dobiti ime, telefon ili bilo koji drugi
  `String`. Kompajler to sprječava;
- **ponašanje je uz podatak.** Maskiranje i siguran `toString()` su dio klase, pa ih nitko ne mora pamtiti napraviti
  na svakom mjestu;
- **pravilo je na jednom mjestu.** Ako se algoritam ikad promijeni, mijenja se samo `Oib.kt`.

S `String`-om bi svaka od ovih stvari ovisila o tome je li netko na svakom mjestu sjetio provjeriti i maskirati.

**2. Zašto `Oib` ima privatni konstruktor i zašto nije `data class`?**

**Privatni konstruktor** znači da `Oib("bilo što")` ne kompajlira izvan klase. Jedini put do objekta je
`Oib.of(...)`, koji prvo provjeri ispravnost. Tako je garancija "svaki `Oib` je ispravan" stvarna, a ne samo
dogovor.

**Nije `data class`** iz tri razloga:
- `data class` generira **`copy()`**, kojim bi se zaobišla provjera: `oib.copy(value = "abc")` bi napravio
  neispravan `Oib`, jer `copy` koristi konstruktor bez provjere;
- generirani **`toString()`** bi ispisao `Oib(value=12345678903)`, točno ono što ne smije završiti u logu. Moglo bi
  se nadjačati, ali je lako zaboraviti;
- od `data class` nam treba samo `equals`/`hashCode` po vrijednosti, a te dvije metode je jednostavno napisati ručno.

Obična klasa s ručno napisanim `equals`, `hashCode` i `toString` daje točno ono što treba, bez rupa.

**3. Na koja sve mjesta OIB može "procuriti" u log, i kako ih ovaj modul zatvara?**

Mjesta gdje OIB može završiti u logu bez da je itko napisao `log.info(oib)`:

| Gdje | Kako bi procurio | Kako je zatvoreno |
|---|---|---|
| `toString()` value objecta | `log.info("patient {}", oib)` ili `"$oib"` u poruci | `Oib.toString()` vraća `*********03` |
| `toString()` entiteta | `log.debug("loaded {}", patient)` ili ispis u debuggeru | `Patient.toString()` vraća samo `Patient(id=1)` |
| poruka exceptiona | `"Invalid OIB: $raw"`, a stack trace ide u log | `InvalidOibException` ima poruku bez vrijednosti, i to je pokriveno testom |
| SQL log s parametrima | Hibernate može logirati vrijednosti parametara | logiramo samo SQL (`org.hibernate.SQL`), ne parametre; spec: isključeno izvan dev profila |
| odgovori API-ja | `/me` vraća puni OIB | `/me` vraća samo `oibMasked`; puni OIB tek u M18, preko `/me/oib` |

U provjeri je potvrđeno: nakon pokretanja aplikacije i poziva `/me`, broj `12345678903` se u logu ne pojavljuje
nijednom. U M21 to dodatno osiguravamo automatskim testom koji pregledava logove.

**4. Čemu služi `AttributeConverter` i što će se u M18 promijeniti, a što ne?**

`AttributeConverter` pretvara između **tipa u Kotlinu** i **tipa u bazi**. Baza ne zna za `Oib`, nego sprema
`VARCHAR`. Converter kaže Hibernateu: pri spremanju pretvori `Oib` u `String` (`convertToDatabaseColumn`), a pri
čitanju `String` u `Oib` (`convertToEntityAttribute`, preko `Oib.of`, pa se i podatak iz baze provjerava).

**Što se u M18 mijenja:**
- `OibConverter` umjesto `oib.value` sprema **AES-GCM šifrat** (Base64, s nasumičnim IV-om), a pri čitanju ga
  dekriptira. Ključ dolazi iz env varijable `OIB_ENCRYPTION_KEY`;
- `OibHash` umjesto običnog SHA-256 računa **HMAC-SHA256** s tajnim ključem `OIB_HMAC_KEY`.

**Što se ne mijenja:**
- entitet `Patient` (i dalje `var oib: Oib`);
- servisi, kontroleri i DTO-ovi: svi i dalje rade s `Oib`, a da ne znaju da je u bazi kriptiran;
- migracija: stupci `oib_encrypted VARCHAR(255)` i `oib_hash CHAR(64)` su od početka dimenzionirani za kriptirane
  podatke.

Ovo je dobar primjer zašto su slojevi i apstrakcije korisni: odluka *kako* se OIB sprema je na jednom mjestu, pa se
može promijeniti bez diranja ostatka aplikacije.

**5. Zašto `/me`, a ne `/patients/{id}`? Što je `CurrentPatientProvider` i zašto je privremen?**

**`/me` umjesto `/patients/{id}`:** kad bi URL sadržavao id pacijenta, svatko bi mogao probati `/patients/2`,
`/patients/3`... i pokušati vidjeti tuđe podatke. Server bi tada morao provjeravati smije li trenutni korisnik vidjeti
pacijenta s tim id-em. S `/me` takvo pitanje uopće ne postoji: pacijent je **uvijek onaj koji šalje request**, a tko
je to, određuje token, ne URL.

Spec to izričito traži: *"No endpoint takes a patient id."* Dodatna korist: kad dođe pravi login (npr. OAuth2),
mijenja se samo način na koji se token izdaje, a **svi URL-ovi ostaju isti**.

**`CurrentPatientProvider`** je privremeno rješenje za pitanje "tko sam ja?" dok nema autentikacije: vrati prvog
pacijenta iz baze. Privremen je jer u produkciji to očito ne smije tako raditi.

Važno je **gdje** je granica: servis prima `patientId: Long` i ne zna odakle dolazi. U M17 kontroler dobiva
`CurrentPatient` od Spring Securityja (iz tokena), a `CurrentPatientProvider` se briše. `PatientService` i sve što
dolazi poslije (termini u M10) se ne mijenjaju.

**6. Zašto je običan SHA-256 OIB-a nesiguran, iako je "hash"?**

Hash je jednosmjeran: iz hasha se ne može izračunati ulaz. Ali to vrijedi samo kad ulaza ima jako puno. OIB ima
**11 znamenki**, a zadnja je kontrolna, pa postoji samo oko **10¹⁰ ispravnih OIB-a** (deset milijardi).

Napadač koji dođe do baze ne mora "razbiti" hash. Dovoljno mu je izračunati SHA-256 za **svaki** mogući OIB i
usporediti s hashevima u tablici. Moderna grafička kartica računa milijarde SHA-256 hasheva u sekundi, pa bi cijeli
prostor prošao za nekoliko sekundi do minuta. Rezultat je tablica "hash → OIB" za sve pacijente.

**HMAC** (M18) to sprječava jer u izračun ulazi **tajni ključ** (`OIB_HMAC_KEY`) koji nije u bazi. Bez ključa napadač
ne može izračunati nijedan hash, pa ni usporediti. Ključ dolazi iz env varijable, odvojeno od baze, pa curenje baze
samo po sebi ne otkriva OIB-e.

Spec: *"A plain SHA-256 of an 11-digit number can be brute-forced; a keyed HMAC cannot."* Zato je `OibHash` označen
kao privremen i u M18 se obavezno mijenja.
