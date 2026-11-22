# M5: Flyway migracije

## Teorija

### Problem: tko kreira tablice?

Baza je sada prazna. Tablice možeš napraviti na tri načina:

| Način | Problem |
|---|---|
| Ručno u `psql`-u | Nitko drugi ne zna što si napravio. CI, kolega i produkcija imaju drugačiju bazu. |
| Hibernate (`ddl-auto=update`/`create`) | Hibernate pogađa shemu iz Kotlin klasa. Ne zna za parcijalne indekse, `CHECK` ograničenja i preimenovanja (preimenovani stupac vidi kao novi, a stari ostaje ili, s `create`, briše sve podatke). Nema povijesti promjena. |
| **Migracije (Flyway)** | Svaka promjena sheme je SQL datoteka u gitu, s verzijom. Izvršavaju se istim redom na svakoj bazi. |

Spec traži Flyway i `ddl-auto=validate`: **Flyway posjeduje shemu**, a Hibernate (od M6) je samo *provjerava* pri
pokretanju i ruši aplikaciju ako entiteti ne odgovaraju tablicama.

### Kako Flyway radi

1. Pri pokretanju aplikacije (prije nego što ona počne primati requestove) Flyway se spoji na bazu.
2. Pogleda tablicu **`flyway_schema_history`**: koje su migracije već izvršene. Ako je nema, kreira je.
3. Pronađe datoteke u `src/main/resources/db/migration`, izvrši one koje još nisu izvršene, **redom po verziji**, i
   svaku zapiše u povijest.

Ime datoteke je bitno:

```
V1__init.sql
│ │ └── opis (podvlake postaju razmaci u povijesti)
│ └──── DVIJE podvlake
└────── verzija (1, 2, 3 ... ili 1.1, 1.2)
```

### Zlatno pravilo: izvršena migracija se ne mijenja

Za svaku izvršenu migraciju Flyway sprema **checksum** sadržaja. Promijeniš li `V1__init.sql` nakon što se izvršio,
checksum se ne poklapa i aplikacija se **ne pokrene** (`Validate failed: Migration checksum mismatch`).

To je namjerno: produkcijska baza je već izvršila staru verziju V1 i nikad neće izvršiti novu. Da Flyway to dopusti,
tvoja lokalna baza i produkcija bi tiho imale različite sheme.

Promjenu radiš **novom migracijom**: `V2__add_doctor_email.sql` s `ALTER TABLE ...`.

Iznimka je lokalni razvoj prije prvog commita/deploya: tada je OK obrisati bazu (`docker compose down -v`) i urediti
migraciju. Čim je migracija u gitu i netko ju je izvršio, više se ne dira.

### Shema iz speca, ukratko

```sql
CREATE TABLE clinic (
    id         BIGSERIAL PRIMARY KEY,     -- BIGINT koji baza sama povećava
    ...
);

CREATE TABLE doctor (
    id         BIGSERIAL PRIMARY KEY,
    clinic_id  BIGINT NOT NULL REFERENCES clinic (id),   -- foreign key: klinika mora postojati
    ...
    active     BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE slot (
    ...
    starts_at  TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_slot_doctor_time UNIQUE (doctor_id, starts_at)   -- doktor nema dva slota u isto vrijeme
);
```

- **`NOT NULL`, `REFERENCES`, `UNIQUE`** su treći sloj validacije iz speca (§8): čak i ako kod ima bug, baza ne
  prihvaća neispravne podatke.
- **`TIMESTAMPTZ`** sprema točan trenutak u vremenu (interno u UTC-u). `TIMESTAMP` bez zone sprema samo "zidni sat"
  (`2026-11-24 08:00`) bez informacije u kojoj zoni, pa isti zapis može značiti različite trenutke.
- **Imenovana ograničenja** (`CONSTRAINT uq_slot_doctor_time`): ime se pojavi u grešci. U M13 po imenu prevodimo grešku
  baze u kod greške za klijenta (`SLOT_TAKEN`).
- **Indeksi**: `REFERENCES` u Postgresu **ne** kreira indeks automatski. Spec dodaje `ix_slot_doctor_starts` jer ćemo
  često tražiti slotove jednog doktora u vremenskom rasponu.

### Postgres i Flyway 10+

Od verzije 10 Flyway podršku za pojedine baze drži u zasebnim modulima. Za Postgres treba
`org.flywaydb:flyway-database-postgresql`, inače dobiješ grešku *"Unsupported Database: PostgreSQL"*.

## Zadatak

1. **Ovisnosti** u `build.gradle.kts`:
   ```kotlin
   implementation("org.springframework.boot:spring-boot-starter-flyway")
   implementation("org.flywaydb:flyway-database-postgresql")
   ```
   (U Boot 4 Flyway ima vlastiti starter. Stariji tutoriali dodaju samo `flyway-core`.)
2. **`src/main/resources/db/migration/V1__init.sql`** s tablicama **`clinic`, `doctor` i `slot`** iz `SPEC.md` (§5) i
   indeksom `ix_slot_doctor_starts`. Ostale tablice (`patient`, `appointment`, `api_token`) dolaze kasnije, svaka u svojoj
   migraciji.
3. **Pokreni aplikaciju** (Docker i baza moraju biti upaljeni) i u logu pronađi što je Flyway napravio
   (`Migrating schema "public" to version "1 - init"`).
4. **Pogledaj rezultat u bazi:**
   ```bash
   docker compose exec db psql -U moji -d moji_termini
   ```
   ```
   \dt                                   -- popis tablica
   \d slot                               -- stupci, ograničenja i indeksi tablice slot
   select * from flyway_schema_history;  -- povijest migracija
   ```
5. **Ručno ubaci podatke** i probaj prekršiti ograničenja (svaka naredba mora pasti, a ti pročitaj zašto):
   ```sql
   insert into clinic (name, address) values ('Poliklinika Centar', 'Ilica 12, Zagreb');
   insert into doctor (clinic_id, name, specialty, phone) values (1, 'dr. Marko Babić', 'Kardiologija', '01 4567 890');
   insert into slot (doctor_id, starts_at) values (1, '2026-11-24 08:00+01');

   -- sada prekršaji:
   insert into slot (doctor_id, starts_at) values (1, '2026-11-24 07:00Z');  -- isto vrijeme, druga zona zapisa
   insert into doctor (clinic_id, name, specialty, phone) values (999, 'x', 'x', 'x');
   insert into doctor (clinic_id, name, specialty) values (1, 'x', 'x');
   ```
   Prva naredba u bloku prekršaja je zanimljiva: `07:00Z` i `08:00+01` su **isti trenutak**, pa `UNIQUE` puca.
6. **Eksperiment s checksumom:**
   - Dodaj komentar na kraj `V1__init.sql` i pokreni aplikaciju. Pročitaj grešku.
   - Makni komentar. Aplikacija se opet pokrene.
7. **Eksperiment s novom migracijom:**
   - Napravi `V2__test.sql` s `ALTER TABLE clinic ADD COLUMN test VARCHAR(10);`, pokreni aplikaciju i pogledaj
     `flyway_schema_history` i `\d clinic`.
   - Sad je ukloni kako treba za lokalni eksperiment: obriši `V2__test.sql` i napravi `docker compose down -v` +
     `up -d`, tako da Flyway na praznoj bazi izvrši samo V1. (U pravom projektu bi umjesto toga napravio
     `V3__drop_test_column.sql`.)

## Pitanja i odgovori

**1. Zašto Flyway, a ne pustiti Hibernate da sam kreira tablice (`ddl-auto=update`)?**

Hibernate shemu **pogađa** iz Kotlin klasa, a Flyway izvršava točno ono što si napisao.

S `ddl-auto=update` Hibernate:
- **ne zna za ono što nije u entitetima:** parcijalne unique indekse (`WHERE status <> 'CANCELLED'`, ključni za
  R-03), `CHECK` ograničenja, posebne indekse;
- **ne zna za preimenovanja:** preimenovani stupac vidi kao novi, pa doda prazan stupac, a stari ostane s podacima (s
  `create` obriše cijelu bazu);
- **ne briše ništa i ne mijenja tipove**, pa se shema s vremenom raziđe od koda;
- **nema povijesti:** ne zna se tko je, kada i zašto promijenio shemu, i ne može se pregledati u code reviewu.

S Flywayem je svaka promjena SQL datoteka u gitu, prolazi code review i izvršava se istim redom na svakoj bazi:
lokalno, u CI-ju i u produkciji. Hibernate s `ddl-auto=validate` ostaje kao **provjera** da entiteti odgovaraju
tablicama, ali shemu nikad ne mijenja.

**2. Zašto se izvršena migracija ne smije mijenjati? Što radiš kad trebaš promijeniti shemu?**

Produkcijska baza je staru verziju migracije **već izvršila** i nikad je više neće izvršiti. Kad bi promijenio
`V1__init.sql`, nova verzija bi se izvršila samo na novim, praznim bazama (npr. kod kolege ili u CI-ju). Tvoja baza i
produkcija bi tiho imale **različite sheme**, iako izvršavaju "iste" migracije.

Zato Flyway sprema checksum i odbija pokretanje ako se izvršena migracija promijeni.

Kad trebaš promijeniti shemu, napišeš **novu migraciju** s idućom verzijom, npr. `V2__add_doctor_email.sql` s
`ALTER TABLE`. Nova migracija se izvrši na svakoj bazi koja je još nema, pa sve baze dođu u isto stanje.

Iznimka je samo lokalni razvoj, dok migracija još nije commitana ni izvršena nigdje drugdje: tada smiješ obrisati bazu
(`docker compose down -v`) i urediti migraciju.

**3. Što je `flyway_schema_history` i čemu služi checksum?**

`flyway_schema_history` je tablica koju Flyway sam kreira u tvojoj bazi i u kojoj vodi **evidenciju** izvršenih
migracija: verziju, opis, ime datoteke, checksum, kad je izvršena, koliko je trajala i je li uspjela.

Pri svakom pokretanju Flyway je usporedi s datotekama u `db/migration`:
- migracije koje su u datotekama, a nema ih u povijesti, izvrši;
- migracije koje su u povijesti, a nema ih u datotekama, prijavi (vidio si upozorenje *"Schema has a version (2) that
  is newer than the latest available migration (1)"*).

**Checksum** je broj izračunat iz sadržaja datoteke. Ako se datoteka promijeni i za jedan znak, checksum je drugačiji.
Tako Flyway otkrije da je netko mijenjao već izvršenu migraciju i ne pokrene aplikaciju (`Migration checksum
mismatch`), umjesto da tiho nastavi s bazom koja ne odgovara kodu.

**4. Zašto je pravilo "doktor nema dva slota u isto vrijeme" u bazi (`UNIQUE`), a ne samo provjera u Kotlin kodu?**

Provjera u kodu ("postoji li već slot za ovog doktora u ovo vrijeme? ako ne, spremi") ima **race condition**. Dva
requesta istovremeno provjere, oba vide da slota nema i oba ga spreme. Između provjere i spremanja postoji vremenski
prozor u kojem drugi request može ubaciti isti podatak.

`UNIQUE` u bazi je **atomičan**: baza garantira da drugi insert padne, bez obzira na to koliko requestova ili koliko
instanci aplikacije radi istovremeno.

Uz to, baza štiti podatke i od svega što zaobiđe tvoj kod: ručnih insertova (kao u 5. koraku), skripti, budućeg admin
alata ili buga.

Provjera u kodu je i dalje korisna jer klijentu vraća precizan kod greške u uobičajenom slučaju. Spec to radi za
termine (R-03): servis provjeri, ali parcijalni unique indeks je ono što **garantira** ispravnost. To je tema M13 i
M16.

**5. Zašto `TIMESTAMPTZ`, a ne `TIMESTAMP`? Što ti je pokazao insert s `07:00Z`?**

`TIMESTAMP` (bez zone) sprema samo "zidni sat": `2026-11-24 08:00`. Ne zna se je li to 08:00 u Zagrebu, u Londonu ili
u UTC-u, pa isti zapis može značiti različite trenutke, ovisno o tome tko ga čita.

`TIMESTAMPTZ` sprema **točan trenutak u vremenu**. Postgres ulaznu vrijednost s offsetom pretvori u UTC i tako je
spremi, a pri čitanju je prikaže u zoni sesije. Zato se u Kotlinu mapira na `Instant`.

Insert s `07:00Z` je to pokazao: `2026-11-24 08:00+01` i `2026-11-24 07:00Z` su različito zapisani, ali to je **isti
trenutak**. Baza ih je spremila kao istu vrijednost i `UNIQUE (doctor_id, starts_at)` je odbio drugi insert kao
duplikat. S `TIMESTAMP` bi to bila dva različita zapisa, a doktor bi imao dva slota u isto vrijeme.

To je i razlog zašto spec traži da zona bude na klinici (`zone_id`), a ne u podacima: u bazi se spremaju trenuci, a u
zonu klinike pretvaramo tek kad gradimo odgovor (M8).
