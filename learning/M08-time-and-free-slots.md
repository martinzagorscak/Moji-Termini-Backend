# M8: Vrijeme i slobodni termini (R-11)

## Teorija

### Četiri tipa za vrijeme

| Tip | Što predstavlja | Primjer | Gdje ga koristimo |
|---|---|---|---|
| `Instant` | **točan trenutak** na vremenskoj crti, bez zone (interno UTC) | `2026-11-24T07:00:00Z` | entiteti, baza (`TIMESTAMPTZ`), računanje |
| `LocalDate` | samo **kalendarski dan**, bez sata i zone | `2026-11-24` | query parametri `from`/`to` |
| `LocalDateTime` | dan + sat, **bez zone** ("zidni sat") | `2026-11-24T08:00` | skoro nigdje: ne zna se u kojoj je zoni |
| `ZonedDateTime` / `OffsetDateTime` | trenutak **viđen u nekoj zoni** | `2026-11-24T08:00+01:00` | odgovori API-ja |

Pravilo iz speca: **spremaj i računaj u `Instant`**, a u zonu klinike pretvaraj samo na rubovima: kad gradiš odgovor i
kad pretvaraš `from`/`to` datume u trenutke.

**Zona vs offset.** Offset je fiksan pomak (`+01:00`). Zona (`Europe/Zagreb`) je skup pravila koji kaže koji offset
vrijedi kada: zimi `+01:00`, ljeti `+02:00`. Zato klinika ima `zoneId`, a ne offset.

### Ljetno vrijeme (DST)

U `Europe/Zagreb` se 28. 3. 2027. u 02:00 sat pomiče na 03:00:

```
2027-03-28T00:30:00Z  →  01:30+01:00   (još zimsko)
2027-03-28T07:00:00Z  →  09:00+02:00   (već ljetno)
```

Isti "08:00 po lokalnom" je zimi `07:00Z`, a ljeti `06:00Z`. Kad bi offset bio fiksan, ljeti bi svi termini bili sat
krivo. Spec zato traži test barem jednog DST prijelaza.

### `Clock`: jedini izvor "sada"

```kotlin
Instant.now()        // ✗ spec zabranjuje: test ne može kontrolirati "sada"
Instant.now(clock)   // ✓ "sada" dolazi iz beana koji test može zamijeniti
```

Pravila "slot je u budućnosti" ili "termin se još može otkazati" ovise o tome koliko je sati. Kad bi kod zvao
`Instant.now()`, test bi prošao danas, a pao sutra. S `Clock`-om test postavi točan trenutak:

```kotlin
val clock = Clock.fixed(Instant.parse("2026-11-24T07:00:00Z"), ZoneOffset.UTC)
```

U aplikaciji je `Clock` bean (`Clock.systemUTC()`), a servisi ga dobivaju kroz konstruktor, kao i svaku drugu
ovisnost.

### `@Configuration` i `@Bean`

Do sada su beanovi bile tvoje klase s `@Service` i `@Component`. `Clock` nije tvoja klasa, pa ne možeš na nju staviti
anotaciju. Zato ga napraviš metodom:

```kotlin
@Configuration
class TimeConfig {

    @Bean
    fun clock(): Clock = Clock.systemUTC()
}
```

Spring pozove metodu jednom, a povratnu vrijednost registrira kao bean tipa `Clock`.

### Prozor datuma (R-11)

Spec za `from`/`to`:

| Parametar | Default | Pravilo |
|---|---|---|
| `from` | danas (zona klinike) | ne prije danas |
| `to` | `from` + 60 dana | ne prije `from`, prozor najviše 90 dana |

Datumi se pretvaraju u trenutke **u zoni klinike**, kao poluotvoreni interval:

```
from = 2026-11-24, to = 2026-11-24, zona Europe/Zagreb

početak:  2026-11-24T00:00+01:00  =  2026-11-23T23:00Z   (uključivo)
kraj:     2026-11-25T00:00+01:00  =  2026-11-24T23:00Z   (isključivo)
```

Kraj je **početak sljedećeg dana, isključivo** (`<`). Tako je cijeli zadnji dan uključen, bez pogađanja je li zadnja
sekunda `23:59:59` ili `23:59:59.999`.

Uz to slot mora biti u budućnosti, pa je donja granica `max(sada, početak dana)`. Bez toga bi `from = danas` vratio i
jutrošnje termine koji su već prošli.

**Zona za validaciju.** Pravila "ne prije danas" i "najviše 90 dana" provjeravamo jednom za request, u
`Europe/Zagreb` (default zona klinika). Granice prozora računamo za svaku zonu posebno. Sve klinike su danas u
Hrvatskoj, pa je to isto. Ovaj kompromis vrijedi zapisati u `SOLUTION.md`.

### `@Query` (JPQL)

Kad derived query ime postane nečitljivo ili treba usporedba s parametrima, upit napišeš sam:

```kotlin
@Query(
    """
    select s from Slot s
    where s.doctor.id in :doctorIds
      and s.startsAt > :after
      and s.startsAt < :before
    order by s.startsAt, s.id
    """,
)
fun findFreeSlots(doctorIds: Collection<Long>, after: Instant, before: Instant): List<Slot>
```

- JPQL izgleda kao SQL, ali radi s **entitetima i propertyjima** (`Slot`, `s.doctor.id`, `s.startsAt`), a ne s
  tablicama i stupcima.
- `:doctorIds` je imenovani parametar, povezan s parametrom metode istog imena.
- Ispravnost upita (imena entiteta i propertyja) se provjerava **pri pokretanju**, kao i kod derived queryja.

**Napomena:** spec kaže da je slot slobodan kad je u budućnosti **i** nema aktivnog termina. Tablica `appointment`
još ne postoji, pa ovaj upit zasad provjerava samo vrijeme. Drugi uvjet dodajemo u M13 (`not exists (...)`).

### Datumi u query parametrima

```kotlin
@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate? = null
```

`@DateTimeFormat(iso = DATE)` kaže Springu da `?from=2026-11-24` parsira kao ISO datum. Neispravan datum
(`?from=sutra`) Spring odbije s 400 prije nego što se tvoj kod pozove.

## Zadatak

1. **`config/TimeConfig.kt`** s `@Bean fun clock(): Clock = Clock.systemUTC()`.
2. **`doctor/DateWindow.kt`**: obična Kotlin klasa (bez Springa), `data class DateWindow(val from: LocalDate, val to:
   LocalDate)` sa:
   - `companion object` funkcijom `resolve(from: LocalDate?, to: LocalDate?, today: LocalDate): DateWindow`, koja
     primijeni defaultove i pravila iz tablice i baci `InvalidDateWindowException` s porukom koje pravilo je
     prekršeno. Konstante `DEFAULT_DAYS = 60` i `MAX_DAYS = 90`;
   - `startIn(zone: ZoneId): Instant` i `endExclusiveIn(zone: ZoneId): Instant`.
3. **`doctor/InvalidDateWindowException.kt`** s `@ResponseStatus(HttpStatus.BAD_REQUEST)`. U M12 to postaje
   `VALIDATION_FAILED`.
4. **`SlotRepository`:** zamijeni obje dosadašnje metode jednom `@Query` metodom `findFreeSlots` iz teorije.
5. **`DoctorService`:**
   - dobiva `Clock` kroz konstruktor;
   - sve tri metode primaju `from: LocalDate?` i `to: LocalDate?`;
   - privatna `resolveWindow(from, to)` računa "danas" s `LocalDate.now(clock.withZone(DEFAULT_ZONE))`, gdje je
     `DEFAULT_ZONE = ZoneId.of("Europe/Zagreb")` u `companion object`;
   - privatna `freeSlotsOf(doctors: List<Doctor>, window: DateWindow): List<Slot>` grupira doktore po zoni klinike
     (`groupBy { ZoneId.of(it.clinic.zoneId) }`) i za svaku zonu pozove `findFreeSlots` s granicama
     `maxOf(Instant.now(clock), window.startIn(zone))` i `window.endExclusiveIn(zone)`;
   - `getDoctors`, `getDoctor` i `getFreeSlots` koriste `freeSlotsOf` (za jednog doktora: `listOf(doctor)`).
6. **`DoctorController`:** sve tri metode dobivaju `from` i `to` s `@DateTimeFormat(iso = DateTimeFormat.ISO.DATE)`.
7. **Seeder relativno na danas:** slotovi s fiksnim datumima zastarijevaju. Neka seeder dobije `Clock` i radi slotove
   relativno na današnji dan u `Europe/Zagreb`:
   - jedan slot **jučer** (ne smije se pojaviti u odgovoru);
   - dva sutra, jedan prekosutra, jedan za 3 dana (neaktivni doktor);
   - jedan za **70 dana** (vidi se samo s `to` iza defaultnih 60 dana).

   Pomoćna funkcija: `date.atTime(LocalTime.of(h, m)).atZone(ZAGREB).toInstant()`. Za nove podatke treba prazna baza:
   `docker compose down -v` + `up -d`.
8. **Unit testovi** (bez Springa):
   - `DateWindowTest`: defaultovi, točno 90 dana prolazi a 91 ne, `from` u prošlosti, `to` prije `from`, granice
     `startIn`/`endExclusiveIn` za `Europe/Zagreb`;
   - `DoctorMapperTest`: DST, slot u `2027-03-28T00:30:00Z` mora dati `01:30+01:00`, a u `2027-03-28T07:00:00Z` mora
     dati `09:00+02:00`.
9. **Provjera** (dodaj u `http/doctors.http`):
   - `/doctors/1/slots`: nema jučerašnjeg ni slota za 70 dana;
   - `/doctors/1/slots?to=<danas + 80 dana>`: vidi se i slot za 70 dana;
   - `?from=<jučer>`, `?to=<danas + 91 dan>`, `?from=<za 5 dana>&to=<za 4 dana>`, `?from=nije-datum`: sve 400;
   - u SQL logu i dalje 2 upita po pozivu.

## Pitanja i odgovori

**1. Zašto `Clock` bean, a ne `Instant.now()`?**

Pravila iz speca ovise o tome **koliko je sati**: slot je slobodan samo ako je u budućnosti, termin se može otkazati
samo prije početka, a "danas" je default za `from`. Kad bi kod zvao `Instant.now()`, rezultat bi ovisio o stvarnom
trenutku pokretanja:
- test koji danas prolazi sutra pada (ili obrnuto), jer se "sada" pomaknulo;
- granične slučajeve ("termin počinje točno sada", "prelazak na ljetno vrijeme") ne možeš ni namjestiti.

S `Clock` beanom "sada" je **ovisnost** kao i svaka druga. U aplikaciji je `Clock.systemUTC()`, a u testu
`Clock.fixed(...)`, pa test sam odredi koji je trenutak i uvijek daje isti rezultat. Spec zato kaže: *"No
`LocalDateTime.now()` / `Instant.now()` without a clock"* i *"Tests must be deterministic: ... no dependency on the
real current date"*.

U M8 se to vidi u `DateWindow.resolve(..., today)`: test zada `today = 2026-11-24` i provjerava pravila, bez obzira na
to koji je dan stvarno.

**2. Koja je razlika između `Instant`, `LocalDateTime` i `OffsetDateTime`, i zašto entiteti koriste `Instant`?**

- **`Instant`** je **točan trenutak** na vremenskoj crti, bez zone (interno UTC): `2026-11-24T07:00:00Z`. Svi
  ga razumiju jednako, bez obzira na to gdje su.
- **`LocalDateTime`** je "zidni sat" **bez zone**: `2026-11-24T08:00`. Ne zna se je li to 08:00 u Zagrebu ili u
  Londonu, pa ne predstavlja jednoznačan trenutak.
- **`OffsetDateTime`** je trenutak **viđen s određenim pomakom**: `2026-11-24T08:00+01:00`. Jednoznačan je i čitljiv
  ljudima, ali sam offset ne zna pravila ljetnog vremena.

Entiteti koriste `Instant` jer:
- odgovara `TIMESTAMPTZ` u bazi: oba predstavljaju točan trenutak;
- usporedbe su jednostavne i točne: "je li slot nakon sada" je usporedba dvaju `Instant`-a, bez razmišljanja o
  zonama;
- zona pripada **klinici**, a ne podatku. Ista vrijednost se može prikazati u bilo kojoj zoni tek kad gradimo odgovor.

`LocalDateTime` u entitetu bi bio greška: isti zapis bi značio različite trenutke ovisno o zoni servera, a ljeti bi
nastali termini koji "ne postoje" ili postoje dvaput.

**3. Zašto je kraj prozora "početak sljedećeg dana, isključivo", a ne "kraj zadnjeg dana"?**

"Kraj zadnjeg dana" je teško točno zapisati: je li to `23:59:59`, `23:59:59.999` ili `23:59:59.999999`? Ovisno o
preciznosti baze uvijek može ostati mali razmak u koji upadne neki trenutak, pa bi slot u `23:59:59.5` tiho nestao.

**Početak sljedećeg dana, isključivo** (`startsAt < početak dana nakon to`) nema tog problema:
- cijeli zadnji dan je uključen, do posljednjeg djelića sekunde;
- sljedeći dan sigurno nije uključen;
- početak sljedećeg dana je jednoznačan trenutak (`00:00` u zoni klinike).

To je **poluotvoreni interval** `[početak, kraj)`. Takvi intervali se lijepo nadovezuju: kraj jednog je početak
drugog, bez preklapanja i bez rupa. Isti obrazac se koristi za stranice, vremenske raspone i indekse u programiranju
općenito.

**4. Zašto je donja granica `max(sada, početak from dana)`?**

Slot je slobodan samo ako je **u budućnosti** (spec, definicija slobodnog slota i R-02). `from` je datum, a
`startIn(zone)` je **početak** tog dana, ponoć.

Kad je `from` danas (što je default), početak dana je jutros u 00:00. Bez `max(sada, ...)` upit bi vratio i termine od
jutros koji su već prošli, npr. u 14:00 bi se još nudio termin od 09:00. Aplikacija bi ih prikazala kao slobodne, a
rezervacija bi pala sa `SLOT_IN_PAST`.

`maxOf(Instant.now(clock), window.startIn(zone))` uzme kasniji od dva trenutka:
- `from` je danas: granica je **sada**, pa prošli termini od danas nestanu;
- `from` je u budućnosti: granica je **početak tog dana**, jer je on ionako nakon "sada".

U upitu je granica isključiva (`startsAt > :after`), pa ni termin koji počinje točno sada nije slobodan. To odgovara
R-02 (`startsAt > now`).

**5. Što pokazuje DST test, i što bi se dogodilo da klinika ima offset (`+01:00`) umjesto zone (`Europe/Zagreb`)?**

U `Europe/Zagreb` se 28. 3. 2027. u 02:00 sat pomiče na 03:00. Test pokazuje da isti mapper za trenutke prije i
poslije pomaka daje različit offset:

```
2027-03-28T00:30:00Z  →  2027-03-28T01:30+01:00   (zimsko vrijeme)
2027-03-28T07:00:00Z  →  2027-03-28T09:00+02:00   (ljetno vrijeme)
```

Mapper koristi **zonu** klinike (`ZoneId.of(clinic.zoneId)`), a Java iz pravila te zone sama zna koji offset vrijedi
za koji trenutak.

Da klinika ima fiksni **offset** `+01:00`, ljeti bi svi termini bili prikazani **sat ranije**: termin u 09:00 po
lokalnom vremenu (`07:00Z`) bio bi prikazan kao `08:00+01:00`. Pacijent bi došao sat prerano. Isto bi vrijedilo i za
granice prozora: "početak dana" bi ljeti bio pomaknut za sat, pa bi termini od ponoći do 01:00 upali u krivi dan.

Zato spec traži da zona bude na klinici (`zone_id = 'Europe/Zagreb'`) i da se testira barem jedan DST prijelaz.

**6. Zašto je `DateWindow` obična klasa izvan servisa, i zašto `resolve` prima `today` kao parametar umjesto da ga sam
izračuna?**

**Obična klasa izvan servisa:** pravila prozora (defaultovi, "ne prije danas", najviše 90 dana) su čista logika nad
datumima. Ne trebaju bazu, HTTP ni Spring. Kao zasebna klasa:
- testira se u milisekundama, bez pokretanja aplikacije (`DateWindowTest` ima 7 testova i ne dira Spring);
- servis ostaje kratak: samo pozove `resolve`, a ne miješa pravila datuma s upitima;
- isto pravilo koriste sva tri endpointa preko jedne metode, bez kopiranja.

To je isti princip koji spec traži za poslovna pravila: *"Business rules ... live in rule classes ... so they are
tested without Spring and without a database."*

**`today` kao parametar:** kad bi `resolve` sam računao danas (`LocalDate.now()`), ovisio bi o stvarnom datumu i
test bi bio nepouzdan: pravilo "ne prije danas" bi se ponašalo drugačije svaki dan. Ovako je funkcija **čista**: za
iste ulaze uvijek daje isti rezultat. Test zada `today = 2026-11-24`, a servis u aplikaciji računa danas iz `Clock`-a
u zoni `Europe/Zagreb` i proslijedi ga. Odgovornost za "koji je danas dan" ostaje na jednom mjestu, u servisu i
`Clock`-u.
