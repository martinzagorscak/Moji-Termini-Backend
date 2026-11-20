# M2: REST kontroleri i DTO-ovi

## Teorija

### Mapiranje URL-a

Zajednički prefiks staviš na klasu, a ostatak na metode:

```kotlin
@RestController
@RequestMapping("/api/v1/doctors")
class DoctorController {
    @GetMapping            // GET /api/v1/doctors
    @GetMapping("/{id}")   // GET /api/v1/doctors/5
}
```

### Odakle dolaze podaci iz requesta

| Anotacija | Izvor | Primjer |
|---|---|---|
| `@PathVariable` | dio putanje | `/doctors/{id}` → `id: Long` |
| `@RequestParam` | query string | `?specialty=Kardiologija` |
| `@RequestBody` | JSON body (M13) | `POST {"slotId": 5001}` |
| `@RequestHeader` | header (M20) | `Idempotency-Key: ...` |

Spring sam pretvara tipove. Ako pozoveš `/doctors/abc`, a `id` je `Long`, Spring vraća **400** prije nego što tvoja
metoda uopće dobije poziv.

### Povratna vrijednost: objekt ili `ResponseEntity`

- Vratiš li `DoctorResponse`, odgovor je uvijek `200` s tim objektom kao JSON-om.
- `ResponseEntity<DoctorResponse>` ti daje kontrolu nad statusom i headerima: `ResponseEntity.ok(x)`,
  `ResponseEntity.notFound().build()`, a kasnije i `ResponseEntity.created(uri).body(x)` za `201`.

Pravilo: vrati običan objekt kad je odgovor uvijek `200`, a `ResponseEntity` kad status ili headeri ovise o situaciji.

### DTO (Data Transfer Object)

Klasa koja opisuje točno ono što ide preko žice. To je *ugovor* s Android aplikacijom. U Kotlinu su DTO-ovi obične
`data class`, i to je ovdje u redu (za razliku od JPA entiteta, gdje nije).

### Jackson i JSON

- Imena propertyja postaju ključevi u JSON-u (`startsAt` → `"startsAt"`). To je camelCase, kako spec i traži.
- **`null` polja se ispisuju** kao `"room": null`. Spec upravo to traži ("nullable fields are always present"), pa to ne
  gasi. Na internetu ćeš često vidjeti savjet `NON_NULL`, ali on je ovdje pogrešan.
- `OffsetDateTime` se u Jacksonu 3 serijalizira kao ISO string s offsetom: `"2026-11-24T08:00:00+01:00"`. Zato ga
  koristimo u DTO-ima za `startsAt`.

## Zadatak

1. **Počisti M1.** Obriši `HelloController` i `GreetingService`.
2. **Novi paket i DTO-ovi:**
   ```
   com.example.mojiterminibe/
   └── doctor/
       ├── DoctorController.kt
       └── dto/
           ├── DoctorResponse.kt
           └── FreeSlotResponse.kt
   ```
   Polja prepiši točno prema JSON-u iz `SPEC.md` (sekcija `GET /api/v1/doctors`). Razmisli koja su polja nullable.
3. **Hardkodirani podaci** u kontroleru (u M3 ih selimo u servis). Lista od 3 doktora:
   - jedan točno kao u primjeru iz speca (dr. Marko Babić);
   - jedan s `room = null`;
   - jedan **bez slobodnih termina** (prazna lista);
   - barem jedan slot u ljetnom razdoblju, npr. `2027-06-15T09:00:00+02:00`.

   Vrijeme pravi s `OffsetDateTime.parse("2026-11-24T08:00:00+01:00")`.
4. **Tri endpointa:**

   | Endpoint | Ponašanje |
   |---|---|
   | `GET /api/v1/doctors` | Svi doktori sortirani po `name`. Opcionalni `?specialty=` filtrira bez obzira na velika/mala slova. |
   | `GET /api/v1/doctors/{id}` | Jedan doktor ili **404** ako ga nema (`ResponseEntity`). |
   | `GET /api/v1/doctors/{id}/slots` | Samo lista `freeSlots` tog doktora ili **404**. |

5. **Testiranje.** Napravi `http/doctors.http`, koji IntelliJ pokreće klikom:
   ```
   GET http://localhost:8080/api/v1/doctors
   GET http://localhost:8080/api/v1/doctors?specialty=kardiologija
   GET http://localhost:8080/api/v1/doctors/1
   GET http://localhost:8080/api/v1/doctors/999
   GET http://localhost:8080/api/v1/doctors/abc
   GET http://localhost:8080/api/v1/nepostoji
   ```
   Pogledaj status i body svakog odgovora. Za `/abc` i `/nepostoji` Spring vraća svoj default format greške. Zapamti kako
   izgleda, jer ga u M11 zamjenjujemo formatom iz speca.

## Pitanja i odgovori

**1. Zašto `/doctors/abc` vraća 400, a `/doctors/999` vraća 404? Tko u svakom slučaju odlučuje o statusu: Spring ili
tvoj kod?**

Za `/abc` odlučuje **Spring**. Prije poziva metode pokuša pretvoriti `"abc"` u `Long`, ne uspije i vrati 400 (Bad
Request), jer je request neispravno formiran. Tvoja metoda se uopće ne pozove.

Za `/999` odlučuje **tvoj kod**. Request je ispravan, `999` je valjan `Long`, ali doktor s tim id-em ne postoji. To zna
samo tvoj kod, pa on vraća 404 (Not Found).

**2. `GET /doctors` vraća 200 s praznom listom kad filter ništa ne pronađe, a `GET /doctors/{id}` vraća 404 kad doktora
nema. Zašto prazna lista nije greška, a nepostojeći doktor jest?**

`GET /doctors` traži *kolekciju*. Kolekcija uvijek postoji, samo je ponekad prazna. "Nema kardiologa" je ispravan
odgovor na ispravno pitanje, pa je to 200 s `[]`.

`GET /doctors/{id}` traži *jedan konkretan resurs* preko URL-a. Ako ga nema, sam URL pokazuje na nešto što ne postoji,
pa je to 404.

Za klijenta je razlika bitna: na praznu listu aplikacija prikaže "nema slobodnih termina", a na 404 pokaže grešku ili se
vrati natrag.

**3. Kasnije ćemo imati entitet `Doctor` iz baze. Zašto ne vratiti njega direktno, nego imati zaseban `DoctorResponse`?
Što bi se dogodilo s Android aplikacijom kad bi netko u bazi preimenovao stupac?**

DTO je **ugovor s klijentom**, a entitet je **model baze**. Kad bi vraćao entitet, svaka promjena u bazi bi se odmah
vidjela u API-ju. Preimenuješ li stupac ili polje, JSON ključ se promijeni i Android aplikacija prestane parsirati
odgovor, a da nitko nije namjerno mijenjao API.

Uz to:
- entitet može imati polja koja ne smiju van, npr. `oibEncrypted` ili `active`;
- odgovor spaja podatke iz više tablica, npr. `clinic` i `address` dolaze iz tablice `clinic`;
- serijalizacija lazy relacija može izazvati dodatne upite ili exceptione.

S DTO-om bazu možeš slobodno mijenjati, a API ostaje isti.
