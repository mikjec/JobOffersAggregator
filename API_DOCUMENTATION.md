# Dokumentacja API i Architektury – Agregator Ofert Pracy

- **Base URL:** `http://localhost:8080`
- **Format danych:** `JSON` (`Content-Type: application/json`)
- **Uwierzytelnianie:** Bezstanowe (**JWT Bearer Token**) – nagłówek `Authorization: Bearer <token>`
- **Zewnętrzny serwer ofert (TCP Socket):** `localhost:9090` (projekt `Job-scrapper`, szyfrowanie szyfrem Vigenère’a)

---

## 1. Model ról i uprawnień

W systemie występują 3 role (`Role`) oraz dostęp niezalogowany:

| Rola / Stan | Przeglądanie (`GET` ofert i firm) | Tworzenie / Edycja / Usuwanie firm (`Company`) | Tworzenie / Edycja / Usuwanie ofert (`Offer`) | Zarządzanie użytkownikami (`/api/users/**`) |
|---|---|---|---|---|
| **Niezalogowany** | Tak | Nie (`403`) | Nie (`403`) | Nie (`403`) |
| **`USER`** | Tak | Nie (`403`) | Nie (`403`) | Nie (`403`) |
| **`EMPLOYER`** | Tak | Tak – **tylko własne firmy** | Tak – **tylko dla własnych firm** (lub oferty bez przypisanej firmy przy tworzeniu) | Nie (`403`) |
| **`ADMIN`** | Tak | Tak – **wszystkie** | Tak – **wszystkie** | Tak – **wszystkie** |

### Relacje własności
- **Firma (`Company`)** jest przypisana do użytkownika (`userId` / `user_id` w bazie).
  - Gdy `EMPLOYER` tworzy firmę, zostaje automatycznie przypisany jako jej właściciel.
  - `EMPLOYER` może edytować/usuwać wyłącznie firmy, których jest właścicielem (próba modyfikacji cudzej firmy zwraca `403 Forbidden`).
- **Oferta pracy (`Offer`)** może być przypisana do firmy (`companyId` / `company_id` w bazie) lub posiadać `companyId = null` (np. oferty zaimportowane z zewnętrznego serwera `Job-scrapper`).
  - Jeśli przy tworzeniu/edycji oferty podano `companyId`, `EMPLOYER` musi być właścicielem tej firmy (`403 Forbidden` dla cudzej firmy, `404 Not Found` gdy firma nie istnieje).
- **`ADMIN`** omija ograniczenia własności i ma pełny dostęp do wszystkich zasobów.

---

## 2. Zewnętrzny Serwer Ofert (`Job-scrapper`), Klient TCP i Szyfr Vigenère’a

### 2.1. Serwer zewnętrzny (`Job-scrapper`)
- Pobiera do 50 ofert pracy z `https://justjoin.it/` przy użyciu biblioteki **JSoup** (`title` oraz `location`).
- Zapisuje pobrane oferty do pliku `offers.txt` z datą pobrania (`YYYY-MM-DD`) w pierwszym wierszu. Jeśli serwer był już uruchamiany danego dnia i plik zawiera dzisiejszą datę, oferty są odczytywane bezpośrednio z pliku `offers.txt` bez ponownego scrapowania strony.
- Uruchamia wielowątkowy serwer TCP (`ServerSocket` na porcie `9090`), gdzie każde połączenie klienta jest obsługiwane w osobnym wątku (`ClientHandler implements Runnable`).
- Przed wysłaniem każdej linii (`title;location`) przez gniazdo TCP serwer szyfruje ją **szyfrem Vigenère’a** (`VigenereCipher.encrypt`) kluczem z pliku `config.properties` (`vigenere.key=megatajnyklucz`).

### 2.2. Klient TCP w aplikacji `agregator` (`OfferSocketClientService`)
- Implementuje `CommandLineRunner` – uruchamia się **automatycznie przy starcie** aplikacji Spring Boot.
- Łączy się przez `Socket` z `localhost:9090` (konfiguracja w `application.properties`: `offer.server.host`, `offer.server.port`, `offer.server.vigenere-key`).
- Odbiera zaszyfrowane linie, deszyfruje każdą z nich kluczem Vigenère’a (`VigenereCipher.decrypt`), buduje encje `Offer` (`companyId = null`, `isActive = true`) i zapisuje je zbiorczo w bazie MySQL przez `OfferService.importOffers(...)`.
- Jeśli serwer `Job-scrapper` jest wyłączony, aplikacja wypisuje informację w konsoli i kontynuuje start bez błędu.

---

## 3. Autoryzacja i Uwierzytelnianie (`/api/auth`)

Endpointy publiczne (`permitAll`). Hasła są hashowane algorytmem **BCrypt**.

### 3.1. Rejestracja użytkownika
- **Metoda i URL:** `POST /api/auth/register`
- **Body:**
```json
{
  "username": "jan_employer",
  "email": "jan@firma.pl",
  "password": "TajneHaslo123!",
  "role": "EMPLOYER"
}
```
*(Pole `role` przyjmuje wartości `USER`, `EMPLOYER`, `ADMIN`; jeśli pominięte, domyślnie ustawiane jest `USER`.)*
- **Odpowiedź `201 Created`:**
```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "username": "jan_employer",
  "role": "EMPLOYER"
}
```
- **Odpowiedź `409 Conflict`:** gdy użytkownik o podanym `username` już istnieje.

### 3.2. Logowanie
- **Metoda i URL:** `POST /api/auth/login`
- **Body:**
```json
{
  "username": "jan_employer",
  "password": "TajneHaslo123!"
}
```
- **Odpowiedź `200 OK`:**
```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "username": "jan_employer",
  "role": "EMPLOYER"
}
```

---

## 4. Firmy (`/api/companies`)

### 4.1. Pobierz listę firm
- **Metoda i URL:** `GET /api/companies`
- **Dostęp:** Wszyscy (również niezalogowani)
- **Query Params:** `includeInactive` (opcjonalny, domyślnie `false`)
- **Odpowiedź `200 OK`:**
```json
[
  {
    "id": 1,
    "name": "TechCorp Sp. z o.o.",
    "industry": "Software Development",
    "userId": 1
  }
]
```

### 4.2. Pobierz firmę po ID
- **Metoda i URL:** `GET /api/companies/{id}`
- **Dostęp:** Wszyscy (również niezalogowani)
- **Odpowiedź:** `200 OK` / `404 Not Found`

### 4.3. Pobierz oferty przypisane do firmy
- **Metoda i URL:** `GET /api/companies/{id}/offers`
- **Dostęp:** Wszyscy (również niezalogowani)
- **Query Params:** `includeInactive` (opcjonalny, domyślnie `false`)
- **Odpowiedź:** `200 OK` (lista `OfferDTO`) / `404 Not Found`

### 4.4. Dodaj firmę
- **Metoda i URL:** `POST /api/companies`
- **Dostęp:** `EMPLOYER`, `ADMIN` (`Authorization: Bearer <token>`)
- **Body:**
```json
{
  "name": "TechCorp Sp. z o.o.",
  "industry": "Software Development"
}
```
*(Opcjonalnie `ADMIN` może przekazać `"userId": 2`, aby przypisać firmę do wskazanego użytkownika; dla `EMPLOYER` właściciel jest pobierany z tokena).*
- **Odpowiedź:** `201 Created`

### 4.5. Zaktualizuj firmę
- **Metoda i URL:** `PUT /api/companies/{id}`
- **Dostęp:** `EMPLOYER` (tylko własna firma), `ADMIN` (wszystkie)
- **Body:**
```json
{
  "name": "TechCorp Solutions",
  "industry": "IT Consulting"
}
```
- **Odpowiedź:** `200 OK` / `403 Forbidden` / `404 Not Found`

### 4.6. Soft Delete firmy
- **Metoda i URL:** `PATCH /api/companies/{id}/soft-delete` (lub `DELETE /api/companies/{id}/soft`)
- **Dostęp:** `EMPLOYER` (tylko własna firma), `ADMIN` (wszystkie)
- **Opis:** Ustawia `isActive = false`.
- **Odpowiedź:** `204 No Content` / `403 Forbidden` / `404 Not Found`

### 4.7. Hard Delete firmy
- **Metoda i URL:** `DELETE /api/companies/{id}` (lub `DELETE /api/companies/{id}/hard`)
- **Dostęp:** `EMPLOYER` (tylko własna firma), `ADMIN` (wszystkie)
- **Odpowiedź:** `204 No Content` / `403 Forbidden` / `404 Not Found`

---

## 5. Oferty pracy (`/api/offers`)

### 5.1. Pobierz listę ofert
- **Metoda i URL:** `GET /api/offers`
- **Dostęp:** Wszyscy (również niezalogowani)
- **Query Params:**
  - `includeInactive` (opcjonalny, domyślnie `false`)
  - `companyId` (opcjonalny – filtruje aktywne oferty danej firmy)
- **Odpowiedź `200 OK`:**
```json
[
  {
    "id": 1,
    "title": "Junior Java Developer",
    "location": "Warszawa / Remote",
    "companyId": 1
  },
  {
    "id": 2,
    "title": "Information Security Officer",
    "location": "Poznań",
    "companyId": null
  }
]
```

### 5.2. Pobierz ofertę po ID
- **Metoda i URL:** `GET /api/offers/{id}`
- **Dostęp:** Wszyscy (również niezalogowani)
- **Odpowiedź:** `200 OK` / `404 Not Found`

### 5.3. Dodaj ofertę
- **Metoda i URL:** `POST /api/offers`
- **Dostęp:** `EMPLOYER` (dla własnej firmy lub z `companyId: null`), `ADMIN` (dla dowolnej firmy lub z `companyId: null`)
- **Body:**
```json
{
  "title": "Junior Java Developer",
  "location": "Warszawa / Remote",
  "companyId": 1
}
```
*(Pole `companyId` jest opcjonalne – może być `null`. Jeśli zostanie podane, firma musi istnieć w bazie, a zalogowany `EMPLOYER` musi być jej właścicielem).*
- **Odpowiedź:** `201 Created` / `403 Forbidden` (cudza firma) / `404 Not Found` (nieistniejące `companyId`)

### 5.4. Zaktualizuj ofertę
- **Metoda i URL:** `PUT /api/offers/{id}`
- **Dostęp:** `EMPLOYER` (tylko dla własnej firmy), `ADMIN` (wszystkie)
- **Body:**
```json
{
  "title": "Mid Java Developer",
  "location": "Lublin",
  "companyId": 1
}
```
- **Odpowiedź:** `200 OK` / `403 Forbidden` / `404 Not Found`

### 5.5. Soft Delete oferty
- **Metoda i URL:** `PATCH /api/offers/{id}/soft-delete` (lub `DELETE /api/offers/{id}/soft`)
- **Dostęp:** `EMPLOYER` (tylko dla własnej firmy), `ADMIN` (wszystkie)
- **Opis:** Ustawia `isActive = false`.
- **Odpowiedź:** `204 No Content` / `403 Forbidden` / `404 Not Found`

### 5.6. Hard Delete oferty
- **Metoda i URL:** `DELETE /api/offers/{id}` (lub `DELETE /api/offers/{id}/hard`)
- **Dostęp:** `EMPLOYER` (tylko dla własnej firmy), `ADMIN` (wszystkie)
- **Odpowiedź:** `204 No Content` / `403 Forbidden` / `404 Not Found`

---

## 6. Użytkownicy (`/api/users`)

Wszystkie operacje na `/api/users/**` są dostępne wyłącznie dla roli **`ADMIN`**.

- **`GET /api/users`** &rarr; lista `UserDTO` (`id`, `username`, `email`, `role` – bez hasła)
- **`GET /api/users/{id}`** &rarr; `200 OK` / `404 Not Found`
- **`POST /api/users`** &rarr; `201 Created`
- **`PUT /api/users/{id}`** &rarr; `200 OK` / `404 Not Found`
- **`DELETE /api/users/{id}`** &rarr; `204 No Content` / `404 Not Found`

---

## 7. Testy jednostkowe (JUnit 5 + Mockito)

Testy jednostkowe znajdują się w `src/test/java/pl/pollub/agregator/` i obejmują:
- **`CompanyServiceTest`** – testy wszystkich 13 metod klasy `CompanyService` (warunki brzegowe i sytuacje niepożądane).
- **`OfferServiceTest`** – testy wszystkich 13 metod klasy `OfferService` (w tym `importOffers`, zapis ofert z `companyId = null`, walidacje i uprawnienia).
- **`AgregatorApplicationTests`** – test weryfikujący główne role i konfigurację aplikacji.

Uruchomienie testów:
```bash
./mvnw test
```
