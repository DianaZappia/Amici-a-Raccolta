# Amici a raccolta 📅

A web app to find a time slot when all your friends are free.

- **Admin** (*Diana Zappia* by default, with a password): creates events by choosing the date range, the
  days of the week, the daily hours and the slot length (e.g. December 7–31, 10:00–22:00, 2-hour slots);
  can disable single slots, close voting and delete the event.
- **Friends**: log in with first and last name (no sign-up), tap the cells when they are free
  (or a whole day / a whole column) and changes are saved automatically.
- **Results**: heat map with the number of available people per slot, who is in and who is missing,
  and the 5 best options at the top (★ = everyone is available).
- **Final date**: once decided, the admin sets the day (and optionally the time), shown at the top for everyone.
  Polls can also ask for the day only ("one slot per day").
- **Participant removal**: on the event page the admin can remove a person from that event (with
  confirmation); their availabilities are deleted too. The admin cannot be removed. A removed person who
  still has the page open is told so on their next save, and can join again by voting again.

### Volleyball events

When creating an event the admin can choose "Pallavolo". Before voting, each person declares their membership:

| Choice | Pays |
|---|---|
| Member (*tesserato/a*) | court share |
| Not a member, daily membership | court share + daily fee (default 3 €) |
| Not a member, joins that day | court share + membership fee (default 15 €); from then on counts as a member |

Court share = hourly cost (default 50 €) × hours (default 2) ÷ number of people (default 12).
The number of people is also the maximum number of players: later sign-ups go on a waiting list.
All values can be changed by the admin per event (e.g. beach volley with 8 people); setting the final
time updates the court hours automatically. The admin can also correct a person's membership choice.

The user interface is in Italian.

## Running locally

Requires Docker (for Postgres, started automatically from `compose.yaml`) and Java 17.

```bash
ADMIN_PASSWORD=your-password ./gradlew bootRun     # PowerShell: $env:ADMIN_PASSWORD="..."; ./gradlew bootRun
```

Then open http://localhost:8080. If `ADMIN_PASSWORD` is not set, a temporary one is generated at
startup and printed to the logs.

Tests: `./gradlew test` (they use an in-memory H2 database, no Docker needed).

## Deploying

The app is a regular container (see `Dockerfile`) and needs a Postgres database.
Environment variables to set on the hosting service (e.g. Render, Railway, Fly.io):

| Variable | Example |
|---|---|
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://host:5432/dbname?sslmode=require` |
| `SPRING_DATASOURCE_USERNAME` | database user |
| `SPRING_DATASOURCE_PASSWORD` | database password |
| `ADMIN_PASSWORD` | admin password |
| `PORT` | usually set by the host (default 8080) |

Tables are created/updated automatically at startup.

## Customizing

- **Who the admin is**: `app.admin.first-name` / `app.admin.last-name` in `src/main/resources/application.properties`
  (or the `APP_ADMIN_FIRST_NAME` / `APP_ADMIN_LAST_NAME` environment variables).
- **New event**: just create it from the UI ("+ Nuovo evento" button), no code changes needed.
- **Default form values** (hours, slot length): the `EventForm` class in `service/EventService.kt`.
- **Colors and look**: `src/main/resources/static/css/app.css` (variables at the top of the file).

## Structure

| Folder | Contents |
|---|---|
| `domain/` | JPA entities (participants, events, slots, availabilities) and repositories |
| `auth/` | First/last-name login, admin password, page protection |
| `service/` | Slot generation and voting/results logic |
| `web/` | Page controllers and the JSON API used by the grid |
| `templates/`, `static/` | Thymeleaf pages, CSS and plain JavaScript (no framework) |
