# M6: JPA entiteti i Spring Data repozitoriji

## Teorija

### Od modela do entiteta

U M3 su `Clinic`, `Doctor` i `Slot` bili obične `data class` u memoriji. Sada postaju **JPA entiteti**: klase koje
Hibernate mapira na tablice iz `V1__init.sql`.

```kotlin
@Entity                                   // ovo je entitet: Hibernate ga mapira na tablicu
@Table(name = "doctor")                   // ime tablice (default bi bio ime klase)
class Doctor(
    var name: String,
    var specialty: String,
    var phone: String,
    var defaultRoom: String?,             // stupac default_room (vidi "Imena stupaca")

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "clinic_id")       // stupac s foreign keyem
    var clinic: Clinic,

    var active: Boolean = true,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)   // id generira baza (BIGSERIAL)
    var id: Long? = null
}
```

- **`id: Long? = null`**: novi doktor još nema id. Dobije ga od baze tek pri insertu (`IDENTITY` znači "baza ga
  generira", jer smo u migraciji napisali `BIGSERIAL`). `null` znači "još nije spremljen".
- **`@ManyToOne(fetch = LAZY)`**: mnogo doktora pripada jednoj klinici. `LAZY` znači da se klinika učita tek kad joj
  pristupiš (default za `@ManyToOne` je `EAGER`, što skoro nikad ne želiš).
- **`optional = false`**: govori Hibernateu da je klinika obavezna (u bazi je `NOT NULL`).

### Imena stupaca

Spring Boot automatski pretvara camelCase u snake_case: `defaultRoom` postaje `default_room`, `startsAt` postaje
`starts_at`, `zoneId` postaje `zone_id`. Zato `@Column(name = ...)` pišeš samo kad se imena stvarno razlikuju.

### Zašto entitet NIJE `data class`

`data class` generira `equals`, `hashCode`, `toString` i `copy` iz **svih** polja konstruktora. Kod entiteta to radi
probleme:
- **`toString`** ispisuje sva polja. Za lazy relaciju to znači dodatni upit u bazu (ili exception), a za pacijenta
  (M9) ispis imena i OIB-a u log. Spec ovo izričito zabranjuje.
- **`hashCode`** se mijenja kad entitet dobije `id` pri spremanju. Entitet stavljen u `HashSet` prije spremanja nakon
  spremanja više se ne može pronaći.
- **`equals`** uspoređuje sva polja, a Hibernate interno očekuje identitet: isti redak u bazi u istoj transakciji je
  isti objekt.
- **`copy()`** pravi objekt koji Hibernate ne prati, pa promjene na kopiji tiho ne završe u bazi.

Obična `class` koristi identitet objekta za `equals`/`hashCode`, što je za ovaj projekt dovoljno.

### Kotlin i JPA: dva plugina

JPA ima dva zahtjeva koje Kotlin klase po defaultu ne ispunjavaju:

| Zahtjev | Kotlin default | Rješenje |
|---|---|---|
| Entitet mora imati konstruktor **bez argumenata** (Hibernate prvo napravi prazan objekt, pa popuni polja) | konstruktor ima argumente | `kotlin("plugin.jpa")` generira skriveni konstruktor bez argumenata za `@Entity` klase |
| Klasa mora biti **otvorena** (lazy proxy je podklasa tvog entiteta) | klase su `final` | `allOpen { annotation("jakarta.persistence.Entity") }` otvara `@Entity` klase |

`plugin.spring` iz M1 otvara samo Springove anotacije (`@Service`, `@Component`...), **ne** `@Entity`. Bez `allOpen`
lazy loading tiho ne radi: Hibernate ne može napraviti proxy, pa relaciju učita odmah.

### Spring Data repozitoriji

Napišeš samo interface, a Spring pri pokretanju generira implementaciju:

```kotlin
interface DoctorRepository : JpaRepository<Doctor, Long> {
    //                                    ^entitet ^tip id-a
    fun findByIdAndActiveTrue(id: Long): Doctor?
    fun findAllByActiveTrueOrderByNameAscIdAsc(): List<Doctor>
}
```

`JpaRepository` već ima `findById`, `findAll`, `save`, `count`, `delete`... Ostale upite Spring **izvede iz imena
metode** (derived queries):

```
findAllBy  ActiveTrue  And  SpecialtyIgnoreCase  OrderBy  NameAsc  IdAsc
           └ active = true  └ lower(specialty) = lower(?)  └ order by name asc, id asc
```

- Povratni tip `Doctor?` znači "jedan ili nijedan" (Spring Data razumije Kotlin nullable tipove).
- Ime se provjerava **pri pokretanju**: ako napišeš `findByNmae`, aplikacija se ne pokrene. To je dobro, jer greška
  ne čeka prvi request.
- Za kompliciranije upite postoji `@Query` (M8). Kad ime metode postane predugačko da bi bilo čitljivo, to je znak
  da je vrijeme za `@Query`.

### `ddl-auto=validate`

```properties
spring.jpa.hibernate.ddl-auto=validate
```

Pri pokretanju Hibernate usporedi entitete s tablicama: postoji li svaka tablica, svaki stupac, je li tip
kompatibilan. Ako nešto ne odgovara, aplikacija se **ne pokrene**. Shemu i dalje mijenja samo Flyway.

### Vrijeme: `Instant` u entitetu, `OffsetDateTime` u odgovoru

- U entitetu: `startsAt: Instant` (točan trenutak, odgovara `TIMESTAMPTZ`). Spec: "no `LocalDateTime` in entities".
- U odgovoru: `OffsetDateTime` u zoni klinike, jer spec traži `"2026-11-24T08:00:00+01:00"`:
  ```kotlin
  slot.startsAt.atZone(ZoneId.of(doctor.clinic.zoneId)).toOffsetDateTime()
  ```
  Za `2026-11-24T07:00:00Z` i zonu `Europe/Zagreb` to daje `2026-11-24T08:00+01:00`. Ljeti bi isti izračun dao
  `+02:00`. Detaljno o vremenu u M8.

### Dev seeder

Baza je prazna, a aplikaciji trebaju podaci. Spec traži seeder u Kotlinu (ne SQL migraciju) s `@Profile("dev")`, koji
radi samo kad je baza prazna. U M19 ga proširujemo na sve podatke iz speca, a ovdje ubacuje doktore iz M3.

## Zadatak

1. **Gradle** (`build.gradle.kts`):
   - u `plugins` dodaj `kotlin("plugin.jpa") version "2.3.21"`;
   - `spring-boot-starter-jdbc` zamijeni s `spring-boot-starter-data-jpa` (on već uključuje JDBC i Hikari);
   - dodaj blok:
     ```kotlin
     allOpen {
         annotation("jakarta.persistence.Entity")
         annotation("jakarta.persistence.MappedSuperclass")
         annotation("jakarta.persistence.Embeddable")
     }
     ```
   - **Gradle sync!**
2. **Konfiguracija:**
   - `application.properties`: `spring.jpa.hibernate.ddl-auto=validate`
   - `application-dev.properties`: SQL logovi, da vidiš što Hibernate šalje bazi:
     ```properties
     logging.level.org.hibernate.SQL=DEBUG
     ```
3. **Entiteti** u paketu `doctor/` (jedna datoteka po entitetu): `Clinic.kt`, `Doctor.kt`, `Slot.kt`. Obične klase,
   `id: Long? = null`, `Instant` za `startsAt`. `Slot` ima `@ManyToOne` prema `Doctor`. `Doctor` **nema** listu slotova
   (slotove dohvaćamo zasebnim upitom).
4. **Repozitoriji** (interfacei, zamjenjuju in-memory `DoctorRepository` iz M3):
   - `ClinicRepository : JpaRepository<Clinic, Long>`
   - `DoctorRepository` s metodama za: jednog aktivnog doktora po id-u; sve aktivne sortirane po imenu pa id-u; aktivne
     određene specijalnosti (ignore case), isto sortirane.
   - `SlotRepository` s metodom za slotove jednog doktora sortirane po `startsAt`.
5. **Servis i mapper:**
   - `DoctorService` koristi nove repozitorije. Filtriranje i sortiranje sad radi baza (kroz imena metoda).
   - `Doctor.toResponse(slots: List<Slot>)` i `Slot.toResponse(doctor)` pretvaraju `Instant` u `OffsetDateTime` u zoni
     klinike.
   - `DoctorController` se **ne mijenja**. To je dokaz da su slojevi iz M3 dobro odvojeni.
6. **Seeder** `config/DevDataSeeder.kt`: `@Component @Profile("dev")`, `CommandLineRunner`. Ako je
   `clinicRepository.count() == 0`, spremi klinike, doktore (uključujući neaktivnog) i slotove iz M3. Datume slotova
   stavi u budućnost (npr. prosinac 2026. i lipanj 2027.), da ne zastare odmah.
   - `DatabaseCheck` iz M4 sad možeš obrisati, jer je seeder preuzeo njegovu ulogu (koristi bazu pri pokretanju).
7. **Testovi:** `DoctorServiceTest` iz M3 koristio je in-memory repozitorij koji više ne postoji. Obriši ga. Servis
   je sada uglavnom "pozovi upit pa mapiraj", a to ima smisla testirati protiv prave baze (M16, Testcontainers). Unit
   testovi bez Springa vraćaju se u M9 za rule klase.
8. **Provjera:** pokreni aplikaciju i prođi kroz `http/doctors.http`. Odgovori moraju izgledati isto kao u M3 (osim
   datuma). Pogledaj SQL u logu za svaki poziv.
9. **Eksperimenti:**
   - U `Doctor` dodaj polje `var email: String? = null` i pokreni aplikaciju. Pročitaj grešku (`validate`). Makni polje.
   - U `DoctorRepository` napiši metodu s greškom u imenu (`findAllByActivTrue`). Pročitaj grešku. Popravi.
   - Pozovi `GET /api/v1/doctors` i **prebroji SQL upite** u logu. Zapamti broj, jer je on tema M7.
   - U logu pri pokretanju potraži upozorenje koje spominje `spring.jpa.open-in-view`. I to je tema M7.

## Pitanja i odgovori

**1. Zašto entitet nije `data class`, iako su DTO-ovi?**

DTO je **nepromjenjiva vrijednost** koja putuje preko žice: dva `DoctorResponse` s istim podacima stvarno jesu ista
stvar, pa su `equals`, `hashCode`, `toString` i `copy` iz svih polja upravo ono što želiš.

Entitet je **objekt kojim upravlja Hibernate** i predstavlja redak u bazi. Generirane metode iz `data class` mu
smetaju:
- **`toString`** ispisuje sva polja, uključujući lazy relacije (`clinic`). To okine dodatni upit ili
  `LazyInitializationException`, a za osjetljive podatke (ime i OIB pacijenta, M9) znači ispis osobnih podataka u log.
  Spec to izričito zabranjuje.
- **`hashCode`** se računa iz polja, a `id` se promijeni iz `null` u broj pri spremanju. Entitet spremljen u `HashSet`
  prije `save()` poslije se više ne može pronaći.
- **`equals`** uspoređuje sva polja, a Hibernate očekuje identitet: isti redak u istoj transakciji je isti objekt.
- **`copy()`** pravi objekt koji Hibernate ne prati, pa promjene na kopiji tiho ne završe u bazi.

Zato je entitet obična `class`, a `equals`/`hashCode` ostaju identitet objekta. To je isti razlog zbog kojeg spec
zabranjuje Lombokov `@Data` na entitetima.

**2. Zašto je `id` tipa `Long? = null`, a ne samo `Long`?**

Zato što doktor **nema id dok ga baza ne dodijeli**. Id generira baza pri insertu (`BIGSERIAL` +
`GenerationType.IDENTITY`), pa novi objekt `Doctor(...)` do `save()` nema vrijednost koju bi mogao imati.

`null` ima jasno značenje "još nije spremljen", a Spring Data ga koristi u `save()`:
- `id == null` → entitet je nov → `INSERT`;
- id postoji → entitet već postoji → `UPDATE`.

Alternativa `Long = 0` (kao u Roomu) također radi, ali `0` izgleda kao pravi id. Cijena nullable tipa je
`requireNotNull(id)` u mapperu, gdje znamo da entitet iz baze uvijek ima id.

U seederu se to vidi: `doctorRepository.save(Doctor(...))` vraća doktora koji sada ima id, i baš taj objekt
proslijeđujemo slotovima.

**3. Što rade `plugin.jpa` i `allOpen`, i što bi se dogodilo bez njih?**

JPA ima dva zahtjeva koje Kotlin klase po defaultu ne ispunjavaju:

- **`plugin.jpa`** generira **konstruktor bez argumenata** za `@Entity` klase. Hibernate pri čitanju iz baze prvo
  napravi prazan objekt, pa mu popuni polja, a Kotlin klasa s konstruktorom `Doctor(name, specialty, ...)` takav
  konstruktor nema. Konstruktor je skriven i u Kotlin kodu ga ne možeš pozvati, postoji samo za Hibernate.
  Bez plugina čitanje entiteta iz baze pukne (`No default constructor for entity`).
- **`allOpen`** čini `@Entity` klase **otvorenima** (ne `final`). Za `LAZY` relaciju Hibernate napravi **proxy**:
  podklasu tvog entiteta koja učita podatke tek kad im pristupiš. Od `final` klase ne može napraviti podklasu.
  Bez `allOpen` lazy loading tiho ne radi: Hibernate relaciju učita odmah, a dobiješ samo upozorenje u logu.

`plugin.spring` iz M1 otvara samo Springove anotacije (`@Service`, `@Component`, `@Transactional`), ne `@Entity`, pa je
`allOpen` potreban zasebno.

U SQL logu za `GET /doctors` vidi se da lazy loading radi: klinika se dohvaća **zasebnim** upitom
(`select ... from clinic where id=?`) tek kad mapper pristupi `doctor.clinic.name`.

**4. Kako Spring Data zna koji SQL generirati za `findAllByActiveTrueOrderByNameAscIdAsc`? Kada saznaš da si krivo
napisao ime metode?**

Spring Data pri pokretanju aplikacije **parsira ime metode** i iz njega složi upit:

```
findAllBy | ActiveTrue      | OrderBy | NameAsc   | IdAsc
          | where active=true |       | order by name asc, id asc
```

Svaki dio odgovara **propertyju entiteta** (`active`, `name`, `id`) i ključnoj riječi (`And`, `IgnoreCase`,
`OrderBy`, `Asc`, `True`...). Iz toga nastane JPQL, a Hibernate ga pretvori u SQL. U logu se vidi rezultat:
`select ... from doctor d1_0 where d1_0.active=true order by d1_0.name,d1_0.id`.

Grešku u imenu saznaš **pri pokretanju**, a ne pri prvom pozivu. U eksperimentu je `findAllByActivTrue` srušio
pokretanje s porukom `No property 'activ' found for type 'Doctor'`. Spring javlja da entitet nema property `activ`.

To je dobro: greška se vidi odmah, lokalno, a ne tek kad korisnik pozove endpoint u produkciji. (Room radi slično, ali
još ranije, pri kompajliranju.)

**5. Što se dogodilo kad si u entitet dodao `email`, i zašto je to dobro ponašanje?**

Aplikacija se **nije pokrenula**:

```
Schema validation: missing column [email] in table [doctor]
```

S `ddl-auto=validate` Hibernate pri pokretanju usporedi svaki entitet s tablicom u bazi. Entitet je imao polje `email`,
a tablica `doctor` nema taj stupac, pa je Hibernate prekinuo pokretanje.

To je dobro ponašanje jer:
- **greška je odmah i glasna.** Bez validacije aplikacija bi se pokrenula, a pukla bi tek prvi upit koji čita
  doktora, možda tek u produkciji;
- **Hibernate ne dira shemu.** S `update` bi tiho dodao stupac u bazu, mimo Flywaya, i tvoja baza bi se razišla od
  migracija u gitu;
- **natjera te na ispravan postupak:** novi stupac znači novu Flyway migraciju (`V2__add_doctor_email.sql`), pa tek
  onda polje u entitetu.

Shema ima jednog vlasnika (Flyway), a Hibernate je samo provjerava.

**6. Zašto seeder provjerava `count() == 0` prije ubacivanja?**

Seeder se izvršava pri **svakom** pokretanju aplikacije u dev profilu, a baza (volume) preživi restart. Bez
provjere bi svako pokretanje ponovno ubacilo iste klinike i doktore: nakon pet pokretanja imao bi pet dr. Babića.

Ograničenja u bazi to ne bi spriječila: `UNIQUE (doctor_id, starts_at)` vrijedi po doktoru, a svaki "novi" dr. Babić
dobije novi id, pa se njegovi slotovi ne sudaraju sa starima. Baza bi tiho rasla duplikatima, što je gore od glasne
greške.

`count() == 0` znači "seedaj samo praznu bazu". To je ono što spec traži ("runs once when the patient table is
empty"), i zato drugi start aplikacije u logu ispiše `Database already has data, skipping seed`.

Kad želiš svježe podatke, napraviš `docker compose down -v` + `up -d`: Flyway izgradi tablice, a seeder ih napuni.
