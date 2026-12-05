# Amici a raccolta 📅

Web app per trovare una fascia oraria in cui tutti gli amici sono liberi.

- **Admin** (di default *Diana Zappia*, con password): crea eventi scegliendo il periodo, i giorni della
  settimana, gli orari e la durata delle fasce (es. 7–31 dicembre, 10:00–22:00, fasce da 2 ore);
  può disattivare singole fasce, chiudere le votazioni ed eliminare l'evento.
- **Amici**: entrano con nome e cognome (niente registrazione), toccano le caselle in cui sono liberi
  (o un intero giorno / un'intera colonna) e il salvataggio è automatico.
- **Risultati**: mappa di calore con il numero di disponibili per fascia, chi c'è e chi manca,
  e le 5 opzioni migliori in alto (★ = ci sono tutti).

## Avvio in locale

Serve Docker (per Postgres, avviato in automatico da `compose.yaml`) e Java 17.

```bash
ADMIN_PASSWORD=la-tua-password ./gradlew bootRun     # PowerShell: $env:ADMIN_PASSWORD="..."; ./gradlew bootRun
```

Poi apri http://localhost:8080. Se `ADMIN_PASSWORD` non è impostata, all'avvio ne viene generata una
temporanea e stampata nei log.

Test: `./gradlew test` (usano un database H2 in memoria, non serve Docker).

## Messa online

L'app è un normale container (vedi `Dockerfile`) e ha bisogno di un database Postgres.
Variabili d'ambiente da impostare sul servizio di hosting (es. Render, Railway, Fly.io):

| Variabile | Esempio |
|---|---|
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://host:5432/nomedb?sslmode=require` |
| `SPRING_DATASOURCE_USERNAME` | utente del database |
| `SPRING_DATASOURCE_PASSWORD` | password del database |
| `ADMIN_PASSWORD` | password dell'admin |
| `PORT` | di solito impostata dall'hosting (default 8080) |

Le tabelle vengono create/aggiornate automaticamente all'avvio.

## Personalizzare

- **Chi è l'admin**: `app.admin.first-name` / `app.admin.last-name` in `src/main/resources/application.properties`
  (oppure le variabili `APP_ADMIN_FIRST_NAME` / `APP_ADMIN_LAST_NAME`).
- **Nuovo evento**: basta crearlo dall'interfaccia (pulsante "+ Nuovo evento"), senza toccare il codice.
- **Valori proposti nel form** (orari, durata): classe `EventForm` in `service/EventService.kt`.
- **Colori e aspetto**: `src/main/resources/static/css/app.css` (variabili in cima al file).

## Struttura

| Cartella | Contenuto |
|---|---|
| `domain/` | Entità JPA (partecipanti, eventi, fasce, disponibilità) e repository |
| `auth/` | Login con nome e cognome, password admin, protezione delle pagine |
| `service/` | Generazione delle fasce e logica di voto/risultati |
| `web/` | Controller delle pagine e API JSON usate dalla griglia |
| `templates/`, `static/` | Pagine Thymeleaf, CSS e JavaScript (senza framework) |
