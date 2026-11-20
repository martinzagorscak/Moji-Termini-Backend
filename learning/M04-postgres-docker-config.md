# M4: PostgreSQL u Dockeru + konfiguracija

## Teorija

### Zašto baza u Dockeru

Postgres možeš instalirati direktno na Mac, ali Docker je bolji izbor za razvoj:
- **Ista verzija svugdje.** Ti, CI i produkcija koriste istu sliku (`postgres:17`), a ne "što god je instalirano".
- **Bez traga na sustavu.** Jednom naredbom bazu podigneš, drugom je obrišeš.
- **Spec traži Docker Compose** (`docker compose up` mora biti dovoljan). U ovom modulu compose podiže samo bazu, a u M22
  dodajemo i aplikaciju.

### `compose.yaml`

```yaml
services:
  db:                                  # ime servisa (koristi se i kao hostname unutar Docker mreže)
    image: postgres:17-alpine          # slika s Docker Huba
    environment:                       # Postgres slika iz ovih varijabli kreira bazu i korisnika
      POSTGRES_DB: ${DB_NAME}
      POSTGRES_USER: ${DB_USERNAME}
      POSTGRES_PASSWORD: ${DB_PASSWORD}
    ports:
      - "5432:5432"                    # port_na_macu:port_u_kontejneru
    volumes:
      - db-data:/var/lib/postgresql/data   # podaci preživljavaju restart kontejnera
    healthcheck:                       # "je li baza spremna primati konekcije?"
      test: ["CMD-SHELL", "pg_isready -U ${DB_USERNAME} -d ${DB_NAME}"]
      interval: 5s
      retries: 10

volumes:
  db-data:
```

`${DB_NAME}` i ostale varijable Docker Compose automatski čita iz datoteke `.env` u istom folderu.

### Kako se Spring spaja na bazu

- **JDBC** je standardni Java API za razgovor s bazom. **Driver** (`org.postgresql:postgresql`) je implementacija za
  Postgres.
- **JDBC URL** kaže gdje je baza: `jdbc:postgresql://localhost:5432/moji_termini`.
- **Connection pool (HikariCP)**: otvaranje konekcije prema bazi je skupo (TCP, autentikacija), pa Spring pri
  pokretanju otvori nekoliko konekcija i *posuđuje* ih requestovima. Kad request završi, konekcija se vraća u pool.
- `spring-boot-starter-jdbc` donosi Hikari i `JdbcTemplate`. Auto-konfiguracija vidi `spring.datasource.*` postavke i sama
  napravi `DataSource` bean. JPA dolazi u M6.

### Vanjska konfiguracija

Spring čita postavke iz više izvora. Kad je ista postavka na više mjesta, **pobjeđuje izvor s višim prioritetom**
(pojednostavljeno, od najvišeg):

1. argumenti naredbenog retka (`--server.port=9000`)
2. **environment varijable**
3. `application-{profil}.properties`
4. `application.properties`

**Placeholderi.** `spring.datasource.password=${DB_PASSWORD}` znači "vrijednost uzmi iz `DB_PASSWORD`". Ako ga nema
nigdje, aplikacija se ne pokrene. Default se piše ovako: `${DB_PASSWORD:tajna}`, ali za tajne to **ne radimo**.

**`.env` u Springu.** Spring sam po sebi ne čita `.env`, ali ga možeš uvesti kao properties datoteku:

```properties
spring.config.import=optional:file:.env[.properties]
```

- `optional:`: ako datoteke nema (npr. u produkciji, gdje su prave env varijable), nije greška.
- `[.properties]`: datoteka nema nastavak `.properties`, pa Springu kažemo kojim formatom da je čita.

Tako `.env` dijele Docker Compose i Spring, a tajne su na **jednom** mjestu koje nije u gitu.

### Tajne nikad u git

- `.env` sadrži stvarne lozinke i ide u `.gitignore`.
- `.env.example` sadrži iste ključeve s lažnim vrijednostima i **ide** u git, da svatko zna što treba postaviti.

Kad je tajna jednom commitana, ostaje u povijesti gita i nakon brisanja, pa se mora smatrati procurenom.

### Profili

Profil je imenovani skup postavki: `application-dev.properties` vrijedi samo kad je profil `dev` aktivan. Bean s
`@Profile("dev")` postoji samo u dev profilu. Spec traži tri profila: `dev`, `test` i `prod`.

Aktivacija: `--spring.profiles.active=dev`, env varijabla `SPRING_PROFILES_ACTIVE=dev` ili u IntelliJu polje *Active
profiles* u run konfiguraciji.

### `CommandLineRunner`

Bean koji implementira `CommandLineRunner` Spring pozove **jednom, nakon što se aplikacija podigne**. Ovdje ga koristimo
za provjeru konekcije, a u M6 i M19 na isti način radimo seeder podataka.

## Zadatak

0. **Instaliraj Docker:** [Docker Desktop](https://www.docker.com/products/docker-desktop/) ili
   [OrbStack](https://orbstack.dev/) (lakši i brži na Macu, za osobnu upotrebu besplatan). Provjeri s
   `docker compose version`.
1. **`.env` i `.env.example`** u rootu projekta:
   ```properties
   DB_NAME=moji_termini
   DB_USERNAME=moji
   DB_PASSWORD=<izmisli lozinku>
   DB_URL=jdbc:postgresql://localhost:5432/moji_termini
   ```
   U `.env.example` umjesto lozinke stavi `change-me`. Dodaj `.env` u `.gitignore` i provjeri s `git status` da se ne
   prikazuje.
2. **`compose.yaml`** u rootu, prema primjeru iz teorije. Pokreni s `docker compose up -d` i provjeri s
   `docker compose ps` da je status `healthy`.
3. **Uđi u bazu** i pogledaj je iznutra:
   ```bash
   docker compose exec db psql -U moji -d moji_termini
   ```
   U `psql`-u probaj `select version();`, `\l` (popis baza) i `\q` (izlaz).
4. **Ovisnosti** u `build.gradle.kts`:
   ```kotlin
   implementation("org.springframework.boot:spring-boot-starter-jdbc")
   runtimeOnly("org.postgresql:postgresql")
   ```
   Driver je `runtimeOnly` jer ga tvoj kod nikad ne zove direktno, nego samo kroz JDBC API.
5. **`application.properties`:** uvezi `.env` i postavi `spring.datasource.url`, `username` i `password` preko
   placeholdera.
6. **Dev profil:**
   - Napravi `application-dev.properties` s `logging.level.com.example.mojiterminibe=DEBUG`.
   - U IntelliJ run konfiguraciji postavi *Active profiles* na `dev`.
7. **`DatabaseCheck`** u paketu `config/`: `@Component` s `@Profile("dev")` koji implementira `CommandLineRunner`, dobiva
   `JdbcTemplate` kroz konstruktor i logira rezultat upita `select version()`:
   ```kotlin
   private val log = LoggerFactory.getLogger(javaClass)
   ...
   val version = jdbcTemplate.queryForObject("select version()", String::class.java)
   log.info("Connected to {}", version)
   ```
8. **Eksperimenti** (pročitaj svaku grešku do kraja):
   - Zaustavi bazu (`docker compose stop`) i pokreni aplikaciju.
   - Promijeni lozinku u `.env` na pogrešnu (samo za Spring, baza je već kreirana sa starom).
   - Pokreni aplikaciju **bez** dev profila i provjeri da se `DatabaseCheck` nije izvršio.
   - Pokreni s env varijablom koja nadjačava `.env`: `DB_PASSWORD=krivo ./gradlew bootRun --args='--spring.profiles.active=dev'`.
     Prođe li konekcija?
   - `docker compose down`, pa `up -d`: jesu li podaci (baza) još tu? Što radi `docker compose down -v`?
9. **Testovi:** `contextLoads` sad podiže cijelu aplikaciju, pa treba bazu. Kad je baza upaljena, test prolazi jer i
   testovi čitaju `.env`. U M16 to zamjenjujemo Testcontainersima, koji za svaki test run sami podignu bazu.

## Pitanja i odgovori

**1. Zašto `.env` ne ide u git, a `.env.example` ide?**

`.env` sadrži **stvarne tajne** (lozinku baze, kasnije ključeve za enkripciju OIB-a i API token). Sve što je jednom
commitano ostaje u povijesti gita zauvijek, i nakon brisanja datoteke. Svatko s pristupom repozitoriju (ili s kopijom
na GitHubu) bi ih vidio, pa bi se tajna morala smatrati procurenom i zamijeniti.

`.env.example` ima iste ključeve s lažnim vrijednostima (`change-me`). On je **dokumentacija**: novi developer (ili ti
za pola godine) odmah vidi koje varijable aplikacija treba, kopira ga u `.env` (`cp .env.example .env`) i upiše svoje
vrijednosti. Kad dodaš novu tajnu u kod, dodaješ je i u `.env.example`.

Obje datoteke imaju svoju ulogu: jedna kaže **što** treba postaviti, druga drži **stvarne vrijednosti** samo lokalno.

**2. Ista varijabla `DB_PASSWORD` je i u `.env` i postavljena kao env varijabla u terminalu. Koja pobjeđuje i zašto je
to korisno?**

Pobjeđuje **env varijabla** iz terminala. `.env` je uvezen kao config datoteka (`spring.config.import`), a env
varijable u Springovom redoslijedu imaju viši prioritet od config datoteka. To smo i vidjeli u eksperimentu:
`DB_PASSWORD=krivo` je nadjačao lozinku iz `.env` i spajanje je palo.

Zašto je to korisno:
- **Ista aplikacija, različita okruženja.** U produkciji nema `.env` (zato `optional:`), a prave vrijednosti dolaze iz
  env varijabli koje postavlja server, Docker ili CI. Kod i `application.properties` se ne mijenjaju.
- **Jednokratno nadjačavanje.** Lokalno možeš probati drugu vrijednost za jedno pokretanje bez diranja datoteka.

Općenito: što je postavka "bliže" pokretanju (argument, env varijabla), to ima veći prioritet od onoga što je
zapakirano u aplikaciji.

**3. Što je connection pool i zašto aplikacija ne otvori novu konekciju za svaki request?**

Connection pool je skup **unaprijed otvorenih konekcija** prema bazi koje aplikacija posuđuje i vraća. Request koji
treba bazu uzme slobodnu konekciju iz poola, izvrši upite i vrati je. Spring Boot koristi HikariCP, s defaultom od 10
konekcija.

Nova konekcija za svaki request bila bi skupa:
- **Sporo.** Svaka nova konekcija znači TCP handshake, autentikaciju i pokretanje novog procesa na strani Postgresa.
  To traje milisekunde, često dulje od samog upita.
- **Opasno za bazu.** Postgres za svaku konekciju pokreće zaseban proces i ima ograničen broj konekcija (default 100).
  Pod opterećenjem bi aplikacija bez poola lako potrošila sve konekcije i baza bi počela odbijati nove.

Pool istovremeno ograničava koliko konekcija aplikacija može koristiti: kad su sve zauzete, sljedeći request čeka
umjesto da preoptereti bazu.

Bonus iz eksperimenta: Hikari ne otvara konekcije pri pokretanju, nego pri prvom upitu. Zato se aplikacija s krivom
lozinkom pokrenula, a pukao je tek `DatabaseCheck`.

**4. Koja je razlika između `docker compose down` i `docker compose down -v`? Što je volume?**

**Volume** je Dockerov prostor za podatke koji živi **izvan kontejnera**. Kontejner je potrošan: kad ga obrišeš,
nestane sve što je zapisao u svoj datotečni sustav. Zato `compose.yaml` mapira `/var/lib/postgresql/data` (gdje
Postgres drži podatke) na imenovani volume `db-data`.

- `docker compose down` zaustavi i **obriše kontejnere** (i mrežu), ali volume ostaje. Nakon `up -d` novi kontejner
  dobije isti volume i svi podaci su tu.
- `docker compose down -v` obriše i **volumeove**. Baza kreće ispočetka, kao da nikad nije postojala.

`down -v` koristiš kad želiš čistu bazu, npr. kad si promijenio `DB_PASSWORD` u `.env`. Postgres slika korisnika i
lozinku postavlja samo pri **prvoj** inicijalizaciji praznog volumea. Ako se volume ne obriše, ostaje stara lozinka.

Za usporedbu: `docker compose stop` samo zaustavi kontejnere, a `start` ih ponovno pokrene. Ni kontejneri ni podaci se
ne brišu.

**5. Zašto `DatabaseCheck` ima `@Profile("dev")`?**

`DatabaseCheck` je **pomoćni alat za razvoj**: lokalno potvrđuje da konfiguracija radi. U produkciji nema svrhu, a
mogao bi i smetati:
- svako pokretanje izvršilo bi dodatni upit i zapisalo verziju baze u log, a produkcijski logovi trebaju sadržavati
  samo bitne stvari;
- da konekcija ne radi, u produkciji to ionako otkriva health check (Actuator, M21), a ne ručni ispis u logu.

S `@Profile("dev")` bean u ostalim profilima **ne postoji**: Spring ga uopće ne kreira. To smo i provjerili: bez
profila u logu nema `Connected to ...`.

Isti obrazac koristimo za seeder (M19). Testni podaci smiju postojati samo u dev profilu, nikako u produkciji.
