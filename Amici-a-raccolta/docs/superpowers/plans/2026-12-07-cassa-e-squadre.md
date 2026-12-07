# Cassa in palestra e squadre bilanciate — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. Steps use checkbox syntax.

**Goal:** Per gli eventi di pallavolo: lista incassi con spunta "pagato" (solo admin) e generazione di 2 squadre bilanciate per "forti/non forti" (flag impostato solo dall'admin).

**Architecture:** Solo colonne nuove e nullable (`ddl-auto=update` le aggiunge senza toccare i dati esistenti, Secret Santa compreso). `paid` e `team` stanno su `EventResponse` (per evento), `strong` su `Participant` (vale per sempre). Logica di divisione in una funzione pura `TeamGenerator`. L'API admin segue il pattern esistente di `AdminApiController`.

**Tech Stack:** Kotlin, Spring Boot, JPA/Hibernate, Thymeleaf, JS vanilla, JUnit + MockMvc.

**Spec:** conversazione del 2026-12-07 (design approvato dall'utente).

## Global Constraints
- Nessuna modifica distruttiva allo schema: solo `Boolean?`/`Int?` nullable nuovi.
- `strong` non va mai in una risposta JSON per i non-admin; `paid` neanche.
- Sempre 2 squadre, ciascuna metà dei confermati (±1 se dispari). Squadre solo tra i confermati (non lista d'attesa).
- Testi in italiano.

## Review Focus
- Persona rimossa dopo la generazione → squadre azzerate.
- Un non-admin che chiama gli endpoint admin → 403.
- Generazione con meno confermati del massimo → 409.
- Evento non pallavolo → 400.
- Tutti forti / nessun forte → comunque squadre da pari dimensione.

---
### Task 1: TeamGenerator (logica pura)
**Files:** Create `src/main/kotlin/it/diana/amiciaraccolta/service/TeamGenerator.kt`; Test `src/test/kotlin/it/diana/amiciaraccolta/TeamGeneratorTests.kt`
**Produces:** `object TeamGenerator { fun split(players: List<Pair<Long, Boolean>>, random: Random = Random.Default): Map<Long, Int> }` (valori 1 o 2).
- [ ] Test: per 12 giocatori con 0..12 forti e molti seed: dimensioni 6/6, differenza forti ≤1; per 7 giocatori dimensioni 4/3; lista vuota → mappa vuota.
- [ ] Implementa: forti mescolati e alternati (squadra di partenza a caso); poi i non forti mescolati, ognuno alla squadra con meno persone (parità a caso).
- [ ] Commit.

### Task 2: Dati e servizio
**Files:** Modify `domain/Entities.kt` (`Participant.strong: Boolean?`, `EventResponse.paid: Boolean?`, `EventResponse.team: Int?`), `service/EventService.kt` (`RosterEntry` + `paid`, `strong`, `team` nullable per i non-admin; `VolleyballView.teamsReady`; `setPaid`, `setStrong`, `generateTeams`; `removeParticipant` azzera le squadre dell'evento).
**Produces:** `fun setPaid(eventId, actor, participantId, paid: Boolean)`, `fun setStrong(eventId, actor, participantId, strong: Boolean)`, `fun generateTeams(eventId, actor)` (409 `NOT_FULL` se i confermati ≠ maxPeople), tutti `requireAdmin` + `requireVolleyball`.
- [ ] Test MockMvc (in `CassaESquadreTests.kt`) per i punti del Review Focus e la visibilità di paid/strong/team.
- [ ] Implementa; esegui `./gradlew test`; commit.

### Task 3: API admin
**Files:** Modify `web/Controllers.kt` (`AdminApiController`): `PUT /participants/{pid}/paid {paid}`, `PUT /participants/{pid}/strong {strong}`, `POST /teams` → `EventView`.
- [ ] Test 403 per non-admin e risposta con vista aggiornata; implementa; commit.

### Task 4: Schermata incassi + squadre (UI)
**Files:** Create `templates/admin/cassa.html`, `static/js/cassa.js`; Modify `AdminController` (`GET /admin/events/{id}/cassa`), `templates/event.html` e `admin/manage.html` (link), `static/js/event.js` (squadre visibili a tutti), `static/css/app.css`.
- Pagina cassa: righe grandi per il telefono, nome e cognome, quota, spunta pagato, toggle forte, Rimuovi, totale incassato/atteso, pulsante "Genera squadre" (attivo solo a posti completi), squadre A/B.
- [ ] Verifica manuale avviando l'app; commit.
