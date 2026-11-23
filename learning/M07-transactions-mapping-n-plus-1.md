# M7: Transakcije, mapiranje i N+1

## Teorija

### Transakcija

Transakcija je skup operacija nad bazom koji se izvrši **u cijelosti ili nikako**. Ako bilo što unutar nje pukne, baza
se vrati u stanje prije transakcije (*rollback*). Zato je kasnije rezervacija termina (M13) jedna transakcija: ili je
termin spremljen sa svim podacima, ili ništa nije spremljeno.

U Hibernateu transakcija ima još jednu ulogu: dok traje, postoji **persistence context**. U njemu žive učitani
entiteti, radi dirty checking i rade lazy relacije. Kad transakcija završi, entiteti postaju *detached*: Hibernate ih
više ne prati, a lazy relacije se više ne mogu učitati.

### `@Transactional`

```kotlin
import org.springframework.transaction.annotation.Transactional   // Springov, NE jakarta.transaction.Transactional

@Service
@Transactional(readOnly = true)       // default za sve metode klase
class DoctorService(...) {

    fun getDoctors(...) { ... }        // readOnly transakcija

    @Transactional                     // metoda koja piše nadjača default
    fun deactivate(id: Long) { ... }
}
```

- Na **klasi** vrijedi za sve javne metode, a na **metodi** nadjača postavku klase.
- Spec: *"Transactions are on service methods (`@Transactional`), read-only where possible."*

**Kako radi:** Spring tvoj servis omota **proxyjem** (to je razlog iz M1 zašto `plugin.spring` otvara klase). Kad
kontroler pozove `doctorService.getDoctors()`, zapravo zove proxy, koji:
1. otvori transakciju (posudi konekciju iz poola);
2. pozove tvoju metodu;
3. na kraju napravi commit (ili rollback ako je izletio exception) i vrati konekciju.

**Zamka (self-invocation):** kad metoda servisa pozove drugu metodu **iste klase** (`this.drugaMetoda()`), poziv ne
prolazi kroz proxy, pa se `@Transactional` na drugoj metodi ignorira. Transakcija vrijedi samo za pozive koji dolaze
izvana.

### `readOnly = true`

- Hibernate preskače dirty checking i flush na kraju, jer si obećao da ništa nećeš mijenjati. Manje posla po requestu.
- Postgres driver dobije signal da je transakcija samo za čitanje, pa pokušaj pisanja pukne.
- Čitatelju koda je odmah jasno da metoda ne mijenja podatke.

### Zašto na servisu

| Mjesto | Problem |
|---|---|
| Kontroler | Transakcija bi trajala i za HTTP dio (serijalizaciju JSON-a). Kontroler ne treba znati za bazu. |
| Repozitorij | Spring Data već svaku metodu repozitorija izvrši u vlastitoj kratkoj transakciji. Ako servis zove dva repozitorija, to su dvije odvojene transakcije: entiteti iz prvog poziva su već detached kad dođe drugi. |
| **Servis** | Jedna transakcija obuhvaća cijeli slučaj upotrebe: sve upite i mapiranje u DTO. |

### Open Session in View (OSIV)

U logu si vidio upozorenje: `spring.jpa.open-in-view is enabled by default`. OSIV drži persistence context otvorenim
**tijekom cijelog HTTP requesta**, uključujući kontroler i serijalizaciju u JSON. Zato je tvoj kod iz M6 radio iako
servis nema `@Transactional`: lazy `doctor.clinic` se učitao jer je OSIV držao sesiju otvorenom.

Zašto je to loše:
- **Konekcija je zauzeta cijeli request**, a ne samo dok traju upiti. Pod opterećenjem se pool brže potroši.
- **Skriva gdje se pristupa bazi.** Lazy relacija može okinuti upit bilo gdje, čak i u Jacksonu dok piše JSON. N+1
  ostane neprimijećen.
- **Briše granicu slojeva**, a spec traži da entiteti ne izlaze iz servisa.

Zato ga gasimo: `spring.jpa.open-in-view=false`. Nakon toga lazy relacija radi **samo unutar transakcije**. Pristupiš
li joj izvan, dobiješ `LazyInitializationException`. To je dobro, jer greška je glasna i odmah pokaže gdje je problem.

### N+1 problem

Za `GET /doctors` s 3 doktora log iz M6 je pokazao **7 upita**:

```
select ... from doctor where active=true ...       ← 1 upit za listu
select ... from slot where doctor_id=?             ← za svakog doktora (N)
select ... from clinic where id=?                  ← za svakog doktora (N)
```

Ime dolazi od "1 upit za listu + N upita za svaki element". Kod nas je to čak 1 + 2N. Za 50 doktora to je 101 upit
umjesto 2. Svaki upit je put do baze i natrag, pa se kašnjenje zbraja.

**Rješenje 1: dohvati relaciju u istom upitu.** `@EntityGraph` kaže Spring Datau da za ovu metodu napravi JOIN i odmah
učita kliniku:

```kotlin
@EntityGraph(attributePaths = ["clinic"])
fun findAllByActiveTrueOrderByNameAscIdAsc(): List<Doctor>
```
```sql
select d.*, c.* from doctor d join clinic c on c.id = d.clinic_id where d.active = true order by d.name, d.id
```

Isti efekt ima JPQL s `join fetch` u `@Query` (M8). Ovdje je `@EntityGraph` jednostavniji jer zadržavamo derived
query metode.

**Rješenje 2: jedan upit za sve, pa grupiranje u memoriji.** Slotove ne možemo JOIN-ati na doktora, jer `Doctor` nema
listu slotova. Umjesto upita po doktoru, dohvatimo slotove **svih** doktora odjednom (`where doctor_id in (...)`) i u
Kotlinu ih grupiramo:

```kotlin
val slotsByDoctorId = slotRepository
    .findAllByDoctorIdInOrderByStartsAtAsc(doctors.map { requireNotNull(it.id) })
    .groupBy { it.doctor.id }
```

`it.doctor.id` ne okida upit: lazy proxy zna svoj id, jer ga ima iz stupca `doctor_id`.

Rezultat: **2 upita**, bez obzira na to koliko je doktora.

## Zadatak

1. **Ugasi OSIV** u `application.properties`: `spring.jpa.open-in-view=false`. Pokreni aplikaciju i pozovi
   `GET /api/v1/doctors`. Dobit ćeš **500**. U logu pronađi `LazyInitializationException` i pročitaj stack trace do
   prvog reda iz tvog paketa: gdje je puklo?
2. **Dodaj `@Transactional(readOnly = true)`** na klasu `DoctorService` (pazi na import). Ponovi poziv: radi, ali u
   logu i dalje prebroji upite (trebalo bi ih biti 7).
3. **Riješi kliniku:** dodaj `@EntityGraph(attributePaths = ["clinic"])` na sve tri metode u `DoctorRepository`.
   Prebroji upite.
4. **Riješi slotove:** u `SlotRepository` dodaj metodu koja dohvaća slotove za kolekciju id-eva doktora, sortirane po
   `startsAt` (`...DoctorIdIn...`). U `getDoctors` dohvati slotove svih doktora jednim upitom i grupiraj ih s
   `groupBy`. Doktor bez slotova mora dobiti praznu listu (`orEmpty()`).
5. **Provjeri broj upita:**

   | Poziv | Prije | Poslije |
   |---|---|---|
   | `GET /doctors` | 7 | 2 |
   | `GET /doctors/1` | 3 | 2 |
   | `GET /doctors?specialty=nema` | | 2 |

   Pogledaj SQL za zadnji slučaj: kako Hibernate izvrši `IN` s praznom listom?
6. Provjeri sve pozive iz `http/doctors.http`: odgovori moraju biti isti kao u M6.
7. **Eksperiment (self-invocation), samo za razumijevanje, ne commitati:**
   - Makni `@Transactional` s klase i stavi ga samo na privatnu metodu `findActiveDoctor`. Što se dogodi s
     `GET /doctors/1` i zašto?
   - Vrati na klasu.

## Pitanja i odgovori

**1. Zašto je s `open-in-view=false` `GET /doctors` vratio 500? Što je `LazyInitializationException`?**

Bez OSIV-a i bez `@Transactional` na servisu svaki poziv repozitorija otvori **vlastitu kratku sesiju** i zatvori je
čim vrati rezultat. `findAllByActiveTrueOrderByNameAscIdAsc()` je vratio doktore, ali sesija je već bila zatvorena, pa
su doktori bili *detached*.

Polje `doctor.clinic` je `LAZY`, odnosno proxy koji zna samo id klinike. Kad je mapper pročitao `doctor.clinic.name`,
proxy je pokušao učitati kliniku iz baze, a sesije nije bilo. Hibernate je bacio `LazyInitializationException` ("could
not initialize proxy - no Session"), a kako ga nitko nije uhvatio, odgovor je bio **500**.

**`LazyInitializationException`** znači: pristupio si lazy relaciji izvan sesije (transakcije) u kojoj je entitet
učitan. Rješenje nije vratiti OSIV, nego osigurati da se sav rad s entitetima, uključujući mapiranje u DTO, odvije
unutar transakcije servisa (`@Transactional`) ili da se relacija dohvati odmah (`@EntityGraph`).

**2. Zašto je OSIV (`open-in-view=true`) loš default, iako je kod s njim "radio"?**

Kod je s OSIV-om "radio" zato što je Spring držao sesiju otvorenom **cijeli HTTP request**, a ne zato što je kod bio
dobro napisan. Cijena:

- **Konekcija je zauzeta cijeli request.** Otvorena sesija drži konekciju iz poola (default 10) i dok se baza uopće
  ne koristi: tijekom serijalizacije JSON-a ili poziva vanjskog servisa. Pod opterećenjem drugi requestovi čekaju na
  slobodnu konekciju.
- **Upiti se skrivaju.** Lazy relacija se može učitati bilo gdje, u kontroleru ili u Jacksonu dok piše JSON. N+1 iz
  M6 (7 upita) je bio upravo takav: nigdje u servisu nije bilo vidljivo da se izvršava toliko upita.
- **Briše granicu slojeva.** Rad s bazom "procuri" iz servisa u kontroler, iako spec traži da entiteti ne izlaze iz
  servisa.

Kad je OSIV ugašen, pristup lazy relaciji izvan transakcije je **glasna greška**, pa se problem vidi odmah, lokalno.
Zato Spring Boot i ispisuje upozorenje kad OSIV nije eksplicitno postavljen.

**3. Što je N+1 problem? Koliko bi upita bilo za 50 doktora prije, a koliko poslije ovog modula?**

**N+1**: jedan upit dohvati listu (1), a zatim se za **svaki** element liste izvrši još jedan upit (N), jer kod
pristupa relaciji koja nije učitana. Svaki upit je put do baze i natrag, pa se kašnjenje zbraja s brojem elemenata.

Kod nas je bilo čak **1 + 2N**: jedan upit za doktore, a za svakog doktora jedan za slotove i jedan za kliniku. U M6 je
to za 3 doktora bilo 7 upita.

| Broj doktora | Prije (1 + 2N) | Poslije |
|---|---|---|
| 3 | 7 | 2 |
| 50 | 101 | 2 |

Poslije je broj upita **konstantan**, bez obzira na broj doktora:
1. doktori s klinikom u jednom upitu (`@EntityGraph` napravi JOIN);
2. slotovi svih doktora u jednom upitu (`where doctor_id in (...)`), grupirani u memoriji s `groupBy`.

Za praznu listu doktora Hibernate `IN` s praznom listom pretvori u `where 1=0`, pa upit odmah vrati prazan rezultat.

**4. Zašto `@Transactional` ide na servis, a ne na kontroler ili repozitorij?**

Transakcija treba obuhvatiti **cijeli slučaj upotrebe**: sve upite i mapiranje u DTO. To je točno ono što radi jedna
metoda servisa.

- **Ne na kontroleru:** transakcija bi trajala i za HTTP dio (serijalizaciju JSON-a), pa bi konekcija bila zauzeta
  dulje nego što treba. To je isti problem kao OSIV. Uz to kontroler ne bi trebao znati da baza uopće postoji.
- **Ne (samo) na repozitoriju:** Spring Data već svaku metodu repozitorija izvrši u vlastitoj kratkoj transakciji. Kad
  servis zove dva repozitorija (doktori pa slotovi), to bi bile dvije odvojene transakcije: entiteti iz prve bi bili
  detached kad dođe druga, a kod pisanja (M13) bi se prva mogla spremiti iako druga pukne.
- **Na servisu:** jedna transakcija za cijelu metodu. Lazy relacije rade za vrijeme mapiranja, a kod pisanja je sve
  ili ništa: ako bilo što pukne, sve se vrati (*rollback*).

Spec: *"Transactions are on service methods (`@Transactional`), read-only where possible."*

**5. Što radi `readOnly = true`?**

`@Transactional(readOnly = true)` kaže da metoda samo čita podatke:

- **Hibernate preskače dirty checking i flush** na kraju transakcije. Ne mora uspoređivati stanje svakog učitanog
  entiteta s kopijom, pa ima manje posla, posebno kad metoda učita puno entiteta.
- **Baza dobije signal** da je transakcija samo za čitanje (`SET TRANSACTION READ ONLY`), pa pokušaj pisanja pukne
  umjesto da se tiho izvrši.
- **Dokumentacija:** čitatelju koda je odmah jasno da metoda ne mijenja podatke.

Zato ga stavljamo na klasu kao default. Metode koje pišu (rezervacija u M13, otkazivanje u M14) dobiju vlastiti
`@Transactional` bez `readOnly`, koji nadjača postavku klase.

**6. Zašto se `@Transactional` ignorira kad metoda pozove drugu metodu iste klase? Što si vidio u eksperimentu?**

`@Transactional` radi preko **proxyja**: Spring oko tvog servisa napravi omotač koji otvori transakciju, pozove tvoju
metodu i na kraju napravi commit ili rollback. Kad kontroler pozove `doctorService.getDoctor()`, poziv prolazi kroz
proxy.

Kad metoda servisa pozove drugu metodu **iste klase**, to je obični `this.findActiveDoctor()`. Poziv ide direktno na
objekt, **mimo proxyja**, pa nitko ne otvori transakciju. Uz to, proxy uopće ne može presresti **privatnu** metodu, pa
Spring `@Transactional` na njoj ignorira i bez self-invocationa.

**Što je eksperiment pokazao:** s `@Transactional` samo na privatnoj `findActiveDoctor` transakcija **nije bila
aktivna** (`TransactionSynchronizationManager.isActualTransactionActive()` je vratio `false`). Ipak, `GET /doctors/1` i
`GET /doctors` su vratili **200**, bez greške.

Razlog je što nakon N+1 popravka ništa više ne pristupa lazy relaciji izvan transakcije: klinika se učita JOIN-om
(`@EntityGraph`), a mapper doktora dobiva kao parametar. Bez tog popravka bi isti eksperiment pukao s
`LazyInitializationException`.

To je zapravo opasniji dio lekcije: **ignorirani `@Transactional` ne javlja grešku.** Za čitanje to ovdje slučajno
prolazi, ali kod pisanja (M13, M14) bi se izgubio rollback, pa bi pola promjena moglo završiti u bazi ako druga
polovica pukne. Pravilo: `@Transactional` stavljaj na javne metode servisa (ili na klasu), jer samo te pozive vidi
proxy.
