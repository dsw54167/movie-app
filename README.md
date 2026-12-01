# movie-app

Serwis katalogu filmów — jeden z dwóch mikroserwisów systemu do oceniania filmów (Movie Rank).
Odpowiada za dodawanie filmów, ich przeglądanie oraz przechowywanie aktualnej średniej oceny,
którą otrzymuje asynchronicznie od serwisu [movie-rank](https://github.com/dsw54167/movie-rank/tree/dev).

## Architektura systemu

```
                    ┌────────────────────┐
                    │ klient API (curl,  │
                    │ Swagger UI, ...)   │
                    └─────────┬──────────┘
                              │ HTTP/JSON
        ┌─────────────────────┴───────────────────────┐
        ▼                                             ▼
┌──────────────────┐   MovieCreatedEvent    ┌──────────────────┐
│    movie-app     │ ─────────────────────► │    movie-rank    │
│ (katalog filmów) │   exchange: movie-app  │ (głosy i ranking)│
│      :8081       │ ◄───────────────────── │      :8080       │
└────────┬─────────┘  MovieRatingChanged    └────────┬─────────┘
         │            exchange: movie-rating         │
         ▼                    ▲  │                   ▼
┌──────────────────┐   ┌──────┴──▼──────┐   ┌──────────────────┐
│  movie-app-db    │   │    RabbitMQ    │   │  movie-rank-db   │
│  PostgreSQL 15   │   │ :5672 / :15672 │   │  PostgreSQL 15   │
└──────────────────┘   └────────────────┘   └──────────────────┘
```

Każdy serwis ma własną bazę danych (wzorzec *database per service*). Serwisy nie wywołują się
nawzajem synchronicznie — wymieniają wyłącznie zdarzenia przez RabbitMQ.

## Technologie

- Java 21, Spring Boot 4.0.2, Gradle
- Spring Web, Spring Data JPA, Spring Validation, Spring Security
- Spring AMQP (RabbitMQ), serializacja wiadomości JSON (`Jackson2JsonMessageConverter`)
- PostgreSQL 15, migracje Liquibase
- Spring Cache (cache `movies`)
- springdoc-openapi (Swagger UI)
- Spring Boot Actuator
- Docker (wieloetapowy `Dockerfile`), Docker Compose

## Wymagania

- Docker z Docker Compose
- Java 21 (tylko do budowania/uruchamiania poza kontenerem)

## Uruchomienie

Plik `docker-compose.yml` w tym repozytorium uruchamia **cały system**: oba backendy, obie bazy
i RabbitMQ (z definicjami kolejek z `rabbit-definition.json`). System nie ma frontendu — wszystkie
dane są udostępniane przez REST API w formacie JSON.

```shell
docker compose up --build
```

| Usługa              | Adres                                       |
|---------------------|---------------------------------------------|
| movie-app (API)     | http://localhost:8081                       |
| Swagger UI          | http://localhost:8081/swagger-ui/index.html |
| movie-rank (API)    | http://localhost:8080                       |
| RabbitMQ panel      | http://localhost:15672                      |
| movie-app-db        | localhost:15433                             |
| movie-rank-db       | localhost:15432                             |
| Zdalny debug (JDWP) | 5005 (movie-app), 5006 (movie-rank)         |

Obraz `movie-rank-backend` jest pobierany z Docker Huba (`michmlyn/movie-rank-backend:2.0`),
obraz `movie-app-backend` jest budowany lokalnie z tego repozytorium.

Budowanie samego JAR-a:

```shell
./gradlew bootJar
```

## API

| Metoda | Ścieżka                      | Opis                                                    | Odpowiedzi |
|--------|------------------------------|---------------------------------------------------------|------------|
| POST   | `/movies`                    | Dodaje film, publikuje `MovieCreatedEvent`              | 201, 400   |
| GET    | `/movies?page={p}&size={s}`  | Stronicowana lista filmów, sortowanie: ocena malejąco (brak oceny na końcu) | 200 |
| GET    | `/movies/{id}`               | Szczegóły filmu                                         | 200, 404   |

Przykład:

```shell
curl -i -X POST http://localhost:8081/movies \
  -H "Content-Type: application/json" \
  -d '{"title": "Diuna: Część druga"}'

curl "http://localhost:8081/movies?page=0&size=10"
```

Odpowiedź (`MovieDto`):

```json
{ "id": 1, "title": "Diuna: Część druga", "rating": null }
```

Pole `rating` jest `null`, dopóki movie-rank nie przeliczy pierwszej średniej.

## Komunikacja asynchroniczna

| Kierunek | Exchange       | Routing key              | Kolejka               | Wiadomość                         |
|----------|----------------|--------------------------|-----------------------|-----------------------------------|
| wysyła   | `movie-app`    | `movie-created-queue-rk` | `movie-created-queue` | `MovieCreatedEvent { id }`        |
| odbiera  | `movie-rating` | `movie-rating-queue-rk`  | `movie-rating-queue`  | `MovieRatingChanged { movieId, rating }` |

Exchange'e (typ `direct`) i trwałe (`durable`) kolejki są tworzone przy starcie RabbitMQ z pliku
`rabbit-definition.json`. Po odebraniu `MovieRatingChanged` serwis aktualizuje kolumnę `rating`
w tabeli `movies` (`MovieRatingChangedListener`).

## Struktura projektu

```
src/main/java/dsw/projects/demo
├── MovieRankApplication.java          # start aplikacji, @EnableCaching, konwerter JSON dla AMQP
├── SecurityConfig.java                # bezstanowa konfiguracja Spring Security
├── GlobalControllerExceptionHandler.java
├── CreateMovieRequest.java / ErrorResponse.java
└── movies
    ├── Movie.java                     # encja JPA (tabela movies)
    ├── MovieRepository.java
    ├── MovieController.java           # REST + publikacja zdarzeń + cache
    ├── MovieDto.java
    ├── MovieCreatedEvent.java         # zdarzenie wychodzące
    ├── MovieRatingChanged.java        # zdarzenie przychodzące
    ├── MovieRatingChangedListener.java
    └── MovieNotFoundException.java
src/main/resources
├── application.yaml
└── db/changelog/db.changelog-master.yaml   # schemat tabeli movies
```

## Konfiguracja

Najważniejsze właściwości w `src/main/resources/application.yaml`:

- `spring.datasource.*` — połączenie z `movie-app-db`
- `spring.rabbitmq.*` — połączenie z brokerem
- `spring.cache.cache-names: movies`

Dane dostępowe (baza, RabbitMQ) są zapisane jawnie na potrzeby środowiska deweloperskiego.
Przed wdrożeniem poza lokalną maszynę należy je przenieść do zmiennych środowiskowych lub
menedżera sekretów i wyłączyć porty debugowe JDWP.

## Uwagi

- API nie wymaga uwierzytelniania (`permitAll`).
- Cache listy filmów jest lokalny (w pamięci instancji) i czyszczony tylko przy dodaniu filmu.
