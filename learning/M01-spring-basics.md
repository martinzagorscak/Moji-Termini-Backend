# M1: Kako Spring radi + prvi endpoint

## Teorija

**Spring Boot** je framework koji pokreće web server (ugrađeni Tomcat) unutar tvoje aplikacije. Ti pišeš klase, a
Spring ih povezuje i poziva.

### IoC kontejner i beanovi

Kad se aplikacija pokrene, Spring napravi "kontejner" s objektima koje zove **beanovi**. Tvoje klase s anotacijama
`@Component`, `@Service` ili `@RestController` Spring sam instancira, i to kao **singleton** (jedna instanca za cijelu
aplikaciju).

### Dependency injection

Princip je isti kao Hilt/Koin na Androidu, samo bez dodatnih anotacija:

```kotlin
@Service
class GreetingService

@RestController
class HelloController(private val greetingService: GreetingService)
// Spring vidi da konstruktor treba GreetingService i ubaci ga
```

Nema `@Inject` ni modula. Ako je klasa bean, a konstruktor traži drugi bean, Spring ih spoji.

### `@SpringBootApplication`

To su zapravo tri anotacije u jednoj:

- `@ComponentScan` skenira paket glavne klase (`com.example.mojiterminibe`) i sve podpakete tražeći beanove. Klasa
  izvan tog paketa **neće** biti pronađena.
- `@EnableAutoConfiguration` gleda što imaš na classpathu i sam konfigurira stvari. Na primjer, kad dodaš web starter,
  sam podigne Tomcat i Jackson.
- `@Configuration` omogućuje da ova klasa definira i vlastite beanove.

### Starteri

Gradle ovisnosti koje u paketu donose sve potrebno za jedno područje. `spring-boot-starter-webmvc` donosi Spring MVC,
Tomcat i Jackson.

- U Boot 4 se web starter zove `spring-boot-starter-webmvc`. Stariji tutoriali koriste `spring-boot-starter-web`.
- Boot 4 koristi Jackson 3, pa je Kotlin modul `tools.jackson.module:jackson-module-kotlin`, a ne više
  `com.fasterxml`.

### Put jednog requesta

```
HTTP GET /hello → Tomcat → DispatcherServlet → tvoj @GetMapping → vraćaš objekt → Jackson → JSON
```

## Zadatak

1. Dodaj `spring-boot-starter-webmvc` i `jackson-module-kotlin` u `build.gradle.kts`.
2. Napravi `HelloController` s `@GetMapping("/hello")` koji vraća `data class HelloResponse(val message: String)`.
3. Pokreni aplikaciju i testiraj s `curl -i http://localhost:8080/hello`.
4. DI eksperiment:
   - Napravi `@Service GreetingService` i ubaci ga u kontroler.
   - Makni `@Service`, pokreni aplikaciju i pročitaj grešku. Onda ga vrati.
   - Promijeni `server.port` i provjeri da aplikacija sluša na drugom portu.
5. U logu pri pokretanju pronađi port i aktivni profil.

## Naučeno iz code reviewa

- **Eksplicitni parametri.** `@RequestParam userName: String = "World"` je bolje nego bez anotacije. Bez nje Spring
  jednostavne tipove tiho tretira kao query parametre, a s anotacijom se odmah vidi odakle vrijednost dolazi. Kotlinov
  default parametar Spring tretira kao "parametar nije obavezan".
- **`private val` za ovisnosti.** Bez `private` je ovisnost javni property klase.
- **Konfiguracija samo za ono što mijenja default.** `server.port=8080` je nepotrebno jer je to već default.

## Pitanja i odgovori

**1. Zašto ne pišeš `GreetingService()` sam u kontroleru?**

Izgubio bi tri stvari:
- **Testabilnost.** U testu kontroleru možeš proslijediti lažni servis (mock). Ako ga kontroler sam kreira, ne možeš ga
  zamijeniti.
- **Lanac ovisnosti.** Kad servis zatreba repozitorij, a repozitorij `DataSource`, svi bi oni morali znati kako se
  graditi. Ovako Spring složi cijeli graf, a ti samo deklariraš što ti treba.
- **Spring funkcionalnosti.** `@Transactional`, sigurnost i caching rade tako da Spring tvoj bean omota *proxyjem*.
  Objekt koji sam napraviš s `GreetingService()` nije proxy, pa npr. `@Transactional` na njemu tiho **ne radi**.

**2. Što ako je `HelloController` u paketu `com.example.other`?**

`@ComponentScan` skenira samo paket glavne klase i njegove podpakete. Kontroler bi se kompajlirao, ali Spring ga ne bi
pronašao, pa endpoint ne bi postojao i `/hello` bi vratio **404**. Aplikacija bi se normalno pokrenula, bez greške.
Zato svi feature paketi idu **ispod** glavnog paketa.

**3. Koliko instanci `GreetingService` postoji ako ga ubaciš u tri kontrolera?**

Jedna. Default scope beana je **singleton**. Iz toga slijedi važno pravilo: beanovi **ne smiju imati promjenjivo stanje
vezano uz request** (npr. `var currentUser` u servisu). Tomcat obrađuje više requestova istovremeno na različitim
dretvama, a svi dijele isti objekt, pa bi se podaci miješali između korisnika. Podaci requesta idu kroz parametre
metoda, a ne u polja beana.

**4. Zašto `GreetingService` nema svoj interface? Nije li `Service` + `ServiceImpl` najbolja praksa?**

Nije. U modernom Springu je preporuka: piši konkretnu klasu, a interface uvedi tek kad za njega postoji stvarni razlog.

Uzorak `Service` + `ServiceImpl` je ostao iz starih verzija Springa i imao je dva tehnička razloga koja danas više ne
vrijede:
- **Proxyji.** Nekad je Spring koristio JDK dynamic proxy, a on radi samo s interfaceima. Danas koristi CGLIB, koji
  pravi podklasu tvoje klase.
  - Kotlin klase su po defaultu `final`, pa se ne mogu nasljeđivati. Zato postoji `kotlin("plugin.spring")`, koji
    automatski otvara klase s anotacijama `@Service`, `@Component`, `@Transactional` itd.
- **Mockanje.** Mockito i MockK danas mockaju i obične klase, uključujući `final`.

Interface ima smisla kad:
- postoji više stvarnih implementacija (npr. `NotificationSender` sa `SmsSender` i `PushSender`);
- se odvajaš od nečeg vanjskog (vanjski API, email, plaćanje), da bi u testovima imao lažnu implementaciju;
- primjer iz ovog projekta: `java.time.Clock`. U produkciji je `Clock.systemUTC()`, a u testovima `Clock.fixed(...)`.

Spring Data repozitoriji su interfaceovi iz drugog razloga: ti pišeš samo interface, a implementaciju generira Spring.

Na Androidu `Repository` interface ima smisla jer je to granica između slojeva (domain ne smije ovisiti o Retrofitu
ili Roomu), a u testovima ViewModela želiš fake. Na backendu servise testiraš pravim rule klasama i pravom bazom
(Testcontainers).

**Pravilo za ovaj projekt:** servisi, rule klase i kontroleri su konkretne klase. Interface uvodimo kad za njega postoji
stvarni razlog, a ne unaprijed (YAGNI).
