# Job Offers Aggregator (`agregator` & `Job-scrapper`)

Kompletny system agregacji i zarządzania ofertami pracy składający się z dwóch współpracujących ze sobą aplikacji:
1. **`Job-scrapper`** – zewnętrzny wielowątkowy serwer TCP (`ServerSocket :9090`), który pobiera oferty pracy z portalu **Just Join IT** za pomocą **JSoup**, buforuje je w pliku `offers.txt` (raz dziennie) i udostępnia przez sieć zaszyfrowane **szyfrem Vigenère’a**.
2. **`agregator`** – główna aplikacja backendowa **Spring Boot** (REST API + **Spring Data JPA / Hibernate** + **MySQL** + **Spring Security / JWT / BCrypt** + **JUnit 5 / Mockito**), która przy starcie automatycznie łączy się z serwerem TCP jako klient (`Socket`), odszyfrowuje oferty i zapisuje je do bazy danych.

---

## 1. Architektura całego systemu

```mermaid
flowchart LR
    subgraph External["1. Zewnętrzne źródło i Serwer TCP (Job-scrapper)"]
        JJ["Portal Just Join IT\n(https://justjoin.it)"]
        JS["JSoup Scraper\n(Main.scrapeOffers)"]
        FILE[("Plik offers.txt\n(cache dzienny YYYY-MM-DD)")]
        SRV["ServerSocket :9090\n+ ClientHandler (Runnable)"]
        VENC["VigenereCipher.encrypt\n(klucz: megatajnyklucz)"]

        JJ -->|"1. HTTP GET (HTML)"| JS
        JS -->|"2. Zapis (1x dziennie)"| FILE
        FILE -->|"3. Odczyt linii"| SRV
        SRV -->|"4. Szyfrowanie"| VENC
    end

    subgraph Backend["2. Główna aplikacja Spring Boot (agregator :8080)"]
        CLI["OfferSocketClientService\n(CommandLineRunner - Socket)"]
        VDEC["VigenereCipher.decrypt\n(klucz: megatajnyklucz)"]
        SEC["Spring Security\n(JwtAuthenticationFilter + BCrypt)"]
        CTRL["REST Controllers\n(Auth, Company, Offer, User)"]
        SVC["Warstwa Service\n(Auth, Company, Offer, User)"]
        REPO["Spring Data JPA\n(JpaRepository)"]
        DB[("Baza MySQL (Docker)\ncompany | offer | user")]

        VENC ==>|"5. Strumień TCP :9090\n(zaszyfrowane linie)"| CLI
        CLI -->|"6. Deszyfrowanie"| VDEC
        VDEC -->|"7. importOffers()"| SVC
        SEC --> CTRL
        CTRL <-->|"DTO"| SVC
        SVC <-->|"Encje JPA"| REPO
        REPO <-->|"SQL / Hibernate"| DB
    end

    USER["Klient REST (Postman / Przeglądarka)"] <-->|"HTTP JSON + Bearer JWT"| SEC
```

---

## 2. Przepływ działania krok po kroku

### A. Pobieranie ofert i komunikacja TCP + Szyfr Vigenère’a

```mermaid
sequenceDiagram
    autonumber
    participant JJ as Just Join IT
    participant File as offers.txt
    participant Server as Job-scrapper (:9090)
    participant Client as agregator (OfferSocketClientService)
    participant DB as MySQL (tabela offer)

    Note over Server,File: Start serwera Job-scrapper
    alt Plik offers.txt ma dzisiejszą datę (YYYY-MM-DD)
        File->>Server: Wczytaj oferty z pliku lokalnego
    else Brak pliku lub stara data
        Server->>JJ: Pobierz HTML przez JSoup
        JJ-->>Server: Zwróć listę ogłoszeń
        Server->>File: Zapisz datę + oferty (title;location)
    end

    Note over Server: Nasłuchiwanie: serverSocket.accept()
    Note over Client: Start Spring Boot (CommandLineRunner.run)
    Client->>Server: Nawiązanie połączenia TCP (new Socket("localhost", 9090))
    Server->>Server: Utworzenie nowego wątku: new Thread(new ClientHandler(...)).start()
    loop Dla każdej oferty z listy
        Server->>Server: VigenereCipher.encrypt("title;location", "megatajnyklucz")
        Server-->>Client: Wysłanie zaszyfrowanej linii (PrintWriter.println)
        Client->>Client: VigenereCipher.decrypt(line, "megatajnyklucz")
    end
    Client->>DB: Zbiorczy zapis (offerService.importOffers -> saveAll)
```

### B. Uwierzytelnianie i autoryzacja (JWT + BCrypt + Role)

```mermaid
sequenceDiagram
    autonumber
    participant U as Klient (Postman)
    participant F as JwtAuthenticationFilter
    participant AC as AuthController / AuthService
    participant CC as Company / Offer Controller
    participant S as Company / Offer Service
    participant DB as MySQL

    U->>AC: POST /api/auth/register lub /api/auth/login
    AC->>DB: Weryfikacja użytkownika + BCryptPasswordEncoder
    AC-->>U: 200/201 { "token": "eyJ...", "username": "...", "role": "EMPLOYER" }

    U->>F: POST /api/companies (Authorization: Bearer eyJ...)
    F->>F: JwtService.isTokenValid() -> ustawienie SecurityContext
    F->>CC: Przekazanie żądania + @AuthenticationPrincipal User
    CC->>S: save(dto, currentUser)
    S->>S: Przypisanie firmy do currentUser (lub verifyOwnership przy edycji)
    S->>DB: Zapis encji Company
    CC-->>U: 201 Created (CompanyDTO)
```

---

## 3. Model Bazy Danych (ERD)

```mermaid
erDiagram
    USER ||--o{ COMPANY : "posiada (user_id)"
    COMPANY ||--o{ OFFER : "publikuje (company_id)"

    USER {
        BIGINT id PK
        VARCHAR username UK
        VARCHAR email
        VARCHAR password "Hash BCrypt"
        VARCHAR role "USER | EMPLOYER | ADMIN"
    }

    COMPANY {
        BIGINT id PK
        VARCHAR name
        VARCHAR industry
        BIGINT user_id FK "Właściciel (User)"
        BOOLEAN is_active "Soft Delete"
    }

    OFFER {
        BIGINT id PK
        VARCHAR title
        VARCHAR location
        BIGINT company_id FK "Nullable dla ofert z importu"
        BOOLEAN is_active "Soft Delete"
    }
```

> [!NOTE]
> Pole `is_active` obsługuje mechanizm **Soft Delete** (miękkiego usuwania) – pozostaje ukryte wewnątrz encji i bazy danych, nie jest eksponowane w obiektach DTO przesyłanych użytkownikowi.

---

## 4. Struktura projektów i plików

### 4.1. Główny projekt: [`agregator`](file:///home/mikolaj/Dokumenty/java/agregator)
```text
agregator/
├── API_DOCUMENTATION.md                  # Szczegółowa dokumentacja endpointów REST
├── README.md                             # Ogólna dokumentacja architektury i działania
├── postman_collection.json               # Gotowa kolekcja testowa do zaimportowania w Postmanie
├── pom.xml                               # Konfiguracja Maven (Spring Boot, Data JPA, Security, JJWT, MySQL)
└── src/
    ├── main/
    │   ├── java/pl/pollub/agregator/
    │   │   ├── AgregatorApplication.java             # Punkt startowy Spring Boot
    │   │   ├── controller/
    │   │   │   ├── AuthController.java               # POST /api/auth/register, /api/auth/login
    │   │   │   ├── CompanyController.java            # CRUD + soft/hard delete + oferty firmy
    │   │   │   ├── OfferController.java              # CRUD + soft/hard delete + filtrowanie
    │   │   │   └── UserController.java               # CRUD użytkowników (tylko ADMIN)
    │   │   ├── dto/
    │   │   │   ├── CompanyDTO.java                   # id, name, industry, userId
    │   │   │   ├── OfferDTO.java                     # id, title, location, companyId
    │   │   │   ├── UserDTO.java                      # id, username, email, role (bez hasła)
    │   │   │   └── auth/
    │   │   │       ├── AuthResponse.java             # token, username, role
    │   │   │       ├── LoginRequest.java             # username, password
    │   │   │       └── RegisterRequest.java          # username, email, password, role
    │   │   ├── entity/
    │   │   │   ├── Company.java                      # Encja JPA (@Table("company")) + Snapshot/DTO
    │   │   │   ├── Offer.java                        # Encja JPA (@Table("offer")) + Snapshot/DTO
    │   │   │   ├── Role.java                         # Enum: USER, EMPLOYER, ADMIN
    │   │   │   └── User.java                         # Encja JPA (@Table("`user`")) implements UserDetails
    │   │   ├── repository/
    │   │   │   ├── CompanyRepository.java            # JpaRepository<Company, Long>
    │   │   │   ├── OfferRepository.java              # JpaRepository<Offer, Long>
    │   │   │   └── UserRepository.java               # JpaRepository<User, Long>
    │   │   ├── security/
    │   │   │   ├── CustomUserDetailsService.java     # Ładowanie encji User z bazy dla Spring Security
    │   │   │   ├── JwtAuthenticationFilter.java      # Filtr OncePerRequestFilter weryfikujący Bearer JWT
    │   │   │   ├── JwtService.java                   # Generowanie i weryfikacja tokenów JWT (HMAC-SHA256)
    │   │   │   ├── SecurityConfig.java               # Reguły dostępu URL, STATELESS, BCryptPasswordEncoder
    │   │   │   └── VigenereCipher.java               # Szyfrowanie i deszyfrowanie szyfrem Vigenère’a
    │   │   └── service/
    │   │       ├── AuthService.java                  # Rejestracja i logowanie
    │   │       ├── CompanyService.java               # Logika biznesowa firm + weryfikacja właściciela
    │   │       ├── OfferService.java                 # Logika biznesowa ofert + importOffers()
    │   │       ├── OfferSocketClientService.java     # Klient TCP (CommandLineRunner) pobierający oferty na starcie
    │   │       └── UserService.java                  # Logika biznesowa użytkowników
    │   └── resources/
    │       ├── application.properties                # Konfiguracja MySQL, Hibernate, JWT oraz klienta Socket
    │       └── schema.sql                            # Schemat DDL tabel
    └── test/
        └── java/pl/pollub/agregator/
            ├── AgregatorApplicationTests.java        # Test ról i głównej klasy aplikacji
            └── service/
                ├── CompanyServiceTest.java           # Testy jednostkowe JUnit 5 + Mockito dla CompanyService
                └── OfferServiceTest.java             # Testy jednostkowe JUnit 5 + Mockito dla OfferService
```

### 4.2. Zewnętrzny serwer: [`Job-scrapper`](file:///home/mikolaj/Dokumenty/java/job-scrapper/Job-scrapper)
```text
Job-scrapper/
├── pom.xml                               # Maven + org.jsoup:jsoup:1.15.3
├── offers.txt                            # Plik z datą (1. wiersz) i zescrapowanymi ofertami
└── src/main/
    ├── java/org/example/
    │   ├── Main.java                     # Scraper JSoup + cache dzienny w pliku + ServerSocket(:9090)
    │   ├── ClientHandler.java            # Wątek obsługi klienta (Runnable) wysyłający zaszyfrowane oferty
    │   └── VigenereCipher.java           # Szyfrowanie wiadomości szyfrem Vigenère’a
    └── resources/
        └── config.properties             # Klucz szyfru (vigenere.key=megatajnyklucz)
```

---

## 5. Jak uruchomić cały system?

### Krok 1: Uruchomienie bazy danych MySQL (Docker)
Upewnij się, że kontener `moj-mysql` działa na porcie `3306`:
```bash
docker start moj-mysql
```

### Krok 2: Uruchomienie zewnętrznego serwera ofert (`Job-scrapper`)
Uruchom klasę [`org.example.Main`](file:///home/mikolaj/Dokumenty/java/job-scrapper/Job-scrapper/src/main/java/org/example/Main.java) w IntelliJ (lub przez Mavena):
- Serwer sprawdzi plik `offers.txt` (jeśli dzisiejszy scrap już był – wczyta z pliku; jeśli nie – pobierze oferty z `https://justjoin.it/` i zapisze do `offers.txt`).
- Otworzy gniazdo `ServerSocket` na porcie `9090` i będzie czekał na połączenia klientów.

### Krok 3: Uruchomienie głównej aplikacji (`agregator`)
Uruchom klasę [`AgregatorApplication`](file:///home/mikolaj/Dokumenty/java/agregator/src/main/java/pl/pollub/agregator/AgregatorApplication.java):
- Hibernate zaktualizuje tabele w bazie `agregator`.
- `OfferSocketClientService` automatycznie połączy się z `localhost:9090`, odbierze zaszyfrowane oferty, odszyfruje je kluczem `megatajnyklucz` i zapisze w tabeli `offer`.
- REST API wystartuje pod adresem `http://localhost:8080`.

### Krok 4: Testowanie API i uruchamianie testów jednostkowych
- **Testy w Postmanie:** zaimportuj plik [`postman_collection.json`](file:///home/mikolaj/Dokumenty/java/agregator/postman_collection.json) (szczegóły wszystkich endpointów znajdują się w [`API_DOCUMENTATION.md`](file:///home/mikolaj/Dokumenty/java/agregator/API_DOCUMENTATION.md)).
- **Testy jednostkowe JUnit 5:**
  ```bash
  ./mvnw test
  ```
