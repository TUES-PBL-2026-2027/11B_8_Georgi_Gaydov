# SetForge — Smart Progressive Overload & Workout Engine

> Integrated Course Project — Software Development (РС), Object-Oriented Programming (ООП), Databases (БД), and Virtualization & Cloud Technologies (ВОТ)

---

## 1. Project Concept, Scope & Subject Alignment

**SetForge** is a web application for building strength-training templates, logging live workout sessions set by set, and automatically calculating progressive overload targets and personal-record milestones upon completion.

To keep the scope realistic for a single developer and focused on clean architecture, domain logic, and relational SQL, the application runs as an **open single-workspace platform without user accounts, passwords, or authentication**.

### Course Alignment Across the Four Subjects

| Subject                          | Concrete Deliverables in SetForge                                                                                                                                                                                                                                                                |
| -------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| **ООП (Java 25)**                | Encapsulated domain model, composition over inheritance (`WorkoutSession` → `SessionState`), interfaces, polymorphism (`ProgressionStrategy`, `SessionCompletedObserver`), constructor injection, and explicit `BigDecimal` arithmetic.                                                          |
| **РС (Architecture & Patterns)** | Strict one-way layered architecture (`web` → `service` → `domain` ← `data`), Repository behind interfaces, Strategy + State + Observer, fail-fast input validation, JUnit 5 unit suite, and incremental Git history.                                                                             |
| **БД (PostgreSQL 18)**           | 3NF relational schema locked in Phase 1 structured tables (Phase 2 `db/setup.sql`), `GENERATED ALWAYS AS IDENTITY`, `NUMERIC(p,s)`, explicit `DEFAULT`/`NOT NULL`, composite PK/UQ, `CHECK`, `ON DELETE`, explicit FK/query B-tree indexes, parameterized JDBC, CTEs, `CROSS JOIN`, and `VIEW`s. |
| **ВОТ (Docker & VM)**            | 3-container Docker Compose stack (`frontend` Nginx Alpine, `backend` Java 25, `db` PostgreSQL 18 with `pg_isready` healthcheck and persistent volume `setforge_pgdata`) deployed on a Rocky Linux VM with `firewalld` (ports `22/SSH`, `80/HTTP`).                                               |

---

## 2. Requirements Specification

### 2.1 Functional Requirements (Use Cases)

#### UC-1: Exercise Catalog & Workout Templates

- **Exercises:** Create, edit, list, and delete exercises (unique name, muscle group, equipment type). Deletion is rejected (`409 Conflict`) if the exercise is referenced in any template, logged set, or milestone (`ExerciseService` pre-check + SQL `ON DELETE RESTRICT`).
- **Templates:** Create workout templates (e.g., _Push Day A_) with ordered exercises (rejecting duplicate `exerciseId` entries with `400 Bad Request`), `target_sets`, rep range (`min_reps–max_reps`), current `working_weight_kg`, and a configured `ProgressionType` (`LINEAR`, `DOUBLE_PROGRESSION`, or `RPE_DELOAD`). Templates can also be edited (transactional item replacement) or deleted (`ON DELETE CASCADE` to template items, `ON DELETE SET NULL` on past sessions).

#### UC-2: Live Workout Session & Set Logging

- Create a workout session (blank or from a template) in `PLANNED` status (`created_at` set automatically), then transition it via `start`, `complete`, or `cancel`.
- When linked to a template, `GET /api/sessions/{id}` also returns `templateTargets` (`sortOrder`, `targetSets`, `minReps`, `maxReps`, `workingWeightKg`) so the UI can pre-fill targets before any sets are logged.
- Log sets (`exerciseId`, `weightKg`, `reps`, required `rpe` `1.0–10.0`) and delete mistyped sets while the session is `IN_PROGRESS`. Logging an extra exercise not present in the template is permitted (ignored by progression, still eligible for 1RM PRs).
- `DELETE /api/sessions/{id}/sets/{setId}` verifies that `setId` belongs to `sessionId` (`404 Not Found` otherwise).
- `setNumber` is computed automatically by the backend (`maxExistingSetNumberForExercise + 1`) so deleting an earlier set never causes numbering collisions.

#### UC-3: Automatic Progressive Overload & Milestone Detection

Completing an `IN_PROGRESS` session transitions it to `COMPLETED` (locking edits) and triggers two independent post-workout reactions, returning both the updated session and newly created milestones:

1. **Progression Target Update** _(when linked to a template)_: Evaluates each template exercise that has **at least 1 logged set** in the session using the template's `ProgressionStrategy`. Updates `TemplateExercise.workingWeightKg` and records `TARGET_WEIGHT_UP` only when `nextWeight > current`, or `DELOAD_TRIGGERED` only when `nextWeight < current`. Template exercises with `0` logged sets are treated as skipped and left unchanged.
2. **PR Detection:** Compares the session's highest positive Estimated 1RM (`est_1rm > 0`) per exercise against all `COMPLETED` sessions **excluding the current session**, recording at most one `NEW_EST_1RM_PR` milestone per exercise when a new record (or initial positive baseline) is achieved. Enforced at the DB level by `UNIQUE (session_id, exercise_id, milestone_type)`.

#### UC-4: Analytics & Leaderboards

- View per-exercise **Personal Record Leaderboards** (best set per session ranked by Estimated 1RM via `RANK() OVER`) and **Weekly Muscle-Group Volume** (working sets & tonnage across all 6 muscle groups per active week, including unworked groups with `0` sets), queried cleanly via `AnalyticsRepository` from PostgreSQL `VIEW`s.

```mermaid
flowchart LR
    Athlete((Athlete))
    subgraph SetForge System
        UC1([UC1: Manage Exercises & Templates])
        UC2([UC2: Run Session & Log/Delete Sets])
        UC3([UC3: Complete Session & Auto-Progress])
        UC4([UC4: View PRs & Weekly Volume])
        UC3_1([Update Next Working Weight])
        UC3_2([Detect Est. 1RM PRs])
        UC4_1([Query SQL Views: RANK / CROSS JOIN])
    end

    Athlete --> UC1
    Athlete --> UC2
    Athlete --> UC3
    Athlete --> UC4
    UC3 -.->|include| UC3_1
    UC3 -.->|include| UC3_2
    UC4 -.->|include| UC4_1
```

### 2.2 Non-Functional Requirements (NFR)

- **NFR-1 — Offline Testability:** Business logic (`domain` and `service`) must run cleanly in isolation via `mvn test` using `InMemory*Repository` with zero dependency on Docker or PostgreSQL.
- **NFR-2 — Relational Data Integrity:** All persistent invariants (`CHECK`, `UNIQUE`, `NOT NULL`, `DEFAULT`, `FK` actions) are enforced by PostgreSQL 18 in 3NF, with zero calculated totals stored as redundant table columns.
- **NFR-3 — Fail-Fast Security & Error Hygiene:** Parameterized `PreparedStatement` queries eliminate SQL injection; malformed inputs fail fast at API boundaries (`400 Bad Request`); exceptions are mapped centrally without leaking stack traces or DB credentials.
- **NFR-4 — Reproducible Deployment & Clean UI Separation:** A fresh clone builds and launches via `.env.example` + `docker compose up --build` behind Nginx reverse proxy, and the frontend contains zero SQL and zero progression/1RM business rules.

---

## 3. Business Logic Rules & Edge Cases

### 3.1 Progression Strategy Rules

Let `targetSets = target.getTargetSets()`, `minReps = target.getMinReps()`, `maxReps = target.getMaxReps()`, and `current = target.getWorkingWeightKg()`.

**Skipped-exercise rule:** Progression is evaluated **only** when `performed.size() >= 1`. If `performed.isEmpty()` (the athlete skipped that template exercise), `ProgressionTargetObserver` leaves `workingWeightKg` unchanged and creates no milestone.

| Strategy                                      | Increase Condition                                                                                       | Hold Condition                                                                                        | Deload Condition                                                                                                            |
| --------------------------------------------- | -------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------- |
| **Linear** (`LINEAR`)                         | `performed.size() >= targetSets`, every set `reps >= minReps`, avg RPE `<= 9.0` → **`current + 2.5 kg`** | Partial sets (`1 <= size < targetSets`), any set `reps < minReps`, or avg RPE `> 9.0` → **unchanged** | _(none — holds weight)_                                                                                                     |
| **Double Progression** (`DOUBLE_PROGRESSION`) | `performed.size() >= targetSets` and **every** set `reps >= maxReps` → **`current + 2.5 kg`**            | Partial sets (`1 <= size < targetSets`), or any set `reps < maxReps` → **unchanged**                  | _(none — holds weight)_                                                                                                     |
| **RPE Auto-Regulation** (`RPE_DELOAD`)        | `performed.size() >= targetSets`, every set `>= minReps`, avg RPE `<= 8.0` → **`current + 2.5 kg`**      | `performed.size() >= targetSets`, every set `>= minReps`, `8.0 < avg RPE < 9.5` → **unchanged**       | Partial sets (`1 <= size < targetSets`), any set `reps < minReps`, or avg RPE `>= 9.5` → **`current * 0.90` (-10% deload)** |

### 3.2 Rounding, `BigDecimal`, Bodyweight Sets, and Epley 1RM Consistency

- **Plate Rounding:** Calculated weights are rounded to the nearest `WEIGHT_ROUNDING_STEP_KG = 2.5` (with floor `>= 0`) using `RoundingMode.HALF_UP` (e.g., `62.5 * 0.90 = 56.25 → 57.5 kg`).
- **Minimum-Weight / `0 kg` Deload Guard:** If `current` is `0.00 kg` (bodyweight) or `2.50 kg` (where `2.50 * 0.90 = 2.25` rounds back to `2.50 kg`), `nextWeight.compareTo(current) == 0`, so `ProgressionTargetObserver` does **not** emit a `DELOAD_TRIGGERED` or `TARGET_WEIGHT_UP` milestone.
- **Safe Division & Java/SQL Epley Parity:** Every `BigDecimal.divide(...)` explicitly specifies scale and `RoundingMode.HALF_UP`. To match PostgreSQL `ROUND(s.weight_kg * (30 + s.reps) / 30.0, 2)` identically without intermediate truncation differences, Java computes:
  - If `weightKg <= 0`: `est_1rm = 0.00` (excluded from `NEW_EST_1RM_PR` milestones)
  - If `reps == 1`: `est_1rm = weightKg.setScale(2, RoundingMode.HALF_UP)`
  - If `reps > 1`: `est_1rm = weightKg.multiply(BigDecimal.valueOf(EPLEY_DIVISOR + reps)).divide(BigDecimal.valueOf(EPLEY_DIVISOR), 2, RoundingMode.HALF_UP)`
- **PR Deduplication & Baseline:** `MilestoneDetectionObserver` queries the highest prior Estimated 1RM across all `COMPLETED` sessions where `session_id <> currentSessionId` (so completing an older `PLANNED` session out of creation order still compares accurately against already-completed workouts). If the session's highest positive Estimated 1RM (`> 0`) beats the prior record (or establishes the first positive baseline), exactly one `NEW_EST_1RM_PR` milestone is recorded for that exercise.

---

## 4. Tech Stack

| Layer / Subject           | Chosen Technology                                                           | Purpose                                                                                                                                                             |
| ------------------------- | --------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Frontend (UI)**         | HTML5, CSS3, Bootstrap 5, Vanilla JS (`Fetch API`)                          | Visualizes workouts/analytics and sends JSON requests. Contains **no business logic and no SQL**.                                                                   |
| **Backend (ООП / РС)**    | **Java 25 (LTS)**, JDK `HttpServer`, `JDBC`, `Jackson`, Maven, `JUnit 5`    | Framework-free layered OOP architecture with constructor injection, parameterized `PreparedStatement` SQL, and fast in-memory tests.                                |
| **Database (БД)**         | PostgreSQL 18 + raw SQL (`db/setup.sql` in Phase 2)                         | 3NF schema locked in Phase 1 structured tables; composite PK/UQ, `CHECK`, `ON DELETE`, explicit FK/query indexes, CTEs, `CROSS JOIN`, `ROW_NUMBER()`, and `RANK()`. |
| **Containers & VM (ВОТ)** | Docker Engine, Docker Compose, Nginx (Alpine), Rocky Linux VM (`firewalld`) | 3 isolated containers (`frontend`, `backend`, `db` with `pg_isready` healthcheck) and persistent volume `setforge_pgdata`.                                          |

---

## 5. System Architecture & Deployment

### 5.1 One-Way Code Layer Dependencies & Package Structure

All dependencies point strictly inward/downward toward `domain`:  
`web (HTTP/JSON) → service (Use Cases & Observers) → domain (Models, Patterns, Repository Interfaces) ← data (JDBC / In-Memory)`

```text
src/main/java/com/setforge/
├── AppMain.java                    # Composition Root (constructor injection wiring)
├── web/                            # HTTP handlers + central JSON/error helper (zero SQL/business logic)
│   ├── BaseApiHandler.java
│   ├── JsonHttpHelper.java
│   ├── ExerciseHandler.java
│   ├── TemplateHandler.java
│   ├── SessionHandler.java
│   └── AnalyticsHandler.java
├── service/                        # Use cases, TransactionRunner abstraction & completion observers
│   ├── ExerciseService.java
│   ├── TemplateService.java
│   ├── WorkoutSessionService.java
│   ├── AnalyticsService.java
│   ├── TransactionRunner.java
│   └── observer/
│       ├── ProgressionTargetObserver.java
│       └── MilestoneDetectionObserver.java
├── domain/                         # Pure domain models, State/Strategy/Observer/Repo contracts (no java.sql.*)
│   ├── model/
│   ├── progression/
│   ├── session/
│   ├── observer/
│   ├── repository/
│   └── exception/
└── data/
    ├── postgres/                   # JDBC PreparedStatement implementations + JdbcTransactionRunner
    └── memory/                     # Thread-safe InMemory*Repository implementations for JUnit 5
```

- **`web/`:** `BaseApiHandler` / `JsonHttpHelper` (instantiated and passed via constructor—not a bag of `static` utilities) centralizes JSON parsing, response headers, path ID extraction, and exception-to-HTTP mapping (`400 Bad Request`, `404 Not Found`, `409 Conflict`, `500 Internal Server Error` without leaking stack traces). Handlers stay thin and contain zero SQL or business rules.
- **`service/` & `domain/`:** Contain domain entities, stateless `SessionState`, `ProgressionStrategy` implementations, `SessionCompletedObserver`s, and repository interfaces. **Zero `java.sql.*` imports.**
  - `ExerciseService.deleteExercise(id)` explicitly checks `templateRepo.existsByExerciseId(id)`, `sessionRepo.existsByExerciseId(id)`, and `milestoneRepo.existsByExerciseId(id)` before calling `exerciseRepo.deleteById(id)`, ensuring `InMemory` tests match PostgreSQL `ON DELETE RESTRICT` (`409 Conflict`).
  - `WorkoutSessionService.completeSession(id)` runs post-completion updates cleanly using `TransactionRunner` in PostgreSQL mode so session status, template weight updates, and milestones commit atomically (with a no-op runner in `InMemory` tests).
- **`data.postgres/` & `data.memory/`:** Implement repository interfaces (`Postgres*Repository` via JDBC, `InMemory*Repository` for isolated JUnit 5 tests). Multi-statement writes such as replacing `template_exercises` in `PostgresTemplateRepository.update(...)` run inside an explicit JDBC transaction (`setAutoCommit(false)` / `commit()` / `rollback()`).

```mermaid
flowchart TB
    AppMain["AppMain (Composition Root — Constructor Injection)"]

    subgraph Presentation["Presentation Layer (web/)"]
        Handlers["ExerciseHandler · TemplateHandler · SessionHandler · AnalyticsHandler"]
        Helper["BaseApiHandler · JsonHttpHelper (Central Error Mapping)"]
    end

    subgraph Logic["Business Logic Layer (service/ + domain/)"]
        Services["ExerciseService · TemplateService · WorkoutSessionService · AnalyticsService"]
        Observers["ProgressionTargetObserver · MilestoneDetectionObserver"]
        Domain["Models · SessionState · ProgressionStrategy · Repository Interfaces"]
    end

    subgraph Data["Data Access Layer (data/)"]
        PG["data.postgres (JDBC): PostgresExerciseRepo · PostgresTemplateRepo · PostgresSessionRepo · PostgresMilestoneRepo · PostgresAnalyticsRepo"]
        MEM["data.memory (Tests): InMemoryExerciseRepo · InMemoryTemplateRepo · InMemorySessionRepo · InMemoryMilestoneRepo · InMemoryAnalyticsRepo"]
    end

    AppMain -.->|wires| Handlers
    AppMain -.->|wires| Services
    AppMain -.->|wires| PG
    Handlers --> Services
    Handlers --> Helper
    Services --> Domain
    Services --> Observers
    Observers --> Domain
    PG -->|implements| Domain
    MEM -->|implements| Domain
```

### 5.2 Container & VM Deployment Diagram

```mermaid
flowchart TB
    Browser["Client Browser (HTML5 + Bootstrap 5 + Vanilla JS)"] -->|HTTP :80| Frontend

    subgraph VM["Rocky Linux VM (firewalld: 22/SSH, 80/HTTP)"]
        subgraph Net["Docker Compose Network (setforge-net)"]
            Frontend["Container: frontend (Nginx :80)<br/>Static UI + Reverse Proxy /api/*"]
            Backend["Container: backend (Java 25 :8080)<br/>Env vars via .env (no hardcoded secrets)"]
            DB[("Container: db (PostgreSQL 18 :5432)<br/>Auto-init: /docker-entrypoint-initdb.d/01_setup.sql<br/>pg_isready healthcheck")]
            Vol[("Named Volume:<br/>setforge_pgdata (/var/lib/postgresql)")]

            Frontend -->|Proxy :8080| Backend
            Backend -->|JDBC PreparedStatement :5432| DB
            DB --- Vol
        end
    end
```

---

## 6. OOP Principles, SOLID & Patterns

### Applied Principles (Lessons 01 & 07 + SOLID)

- **Single Responsibility (SRP):** Separate services (`ExerciseService`, `TemplateService`, `WorkoutSessionService`, `AnalyticsService`), focused observers, and `JsonHttpHelper`.
- **Open/Closed & Liskov Substitution (OCP / LSP):** Adding a new `ProgressionStrategy`, `SessionCompletedObserver`, or `*Repository` requires creating one new class implementing the existing interface—zero edits to `WorkoutSessionService` or `ProgressionTargetObserver`. Every implementation is safely substitutable behind its interface.
- **Interface Segregation & Dependency Inversion (ISP / DIP):** Five narrow aggregate repository interfaces instead of one god-repository; `ProgressionTargetObserver` receives `Map<ProgressionType, ProgressionStrategy>` via constructor injection (wired once in `AppMain`), never instantiating strategies with `new` inside methods.
- **Composition over Inheritance:** `WorkoutSession` composes a stateless `SessionState` (`SessionStateFactory` maps DB `SessionStatus` enums back to `SessionState` instances).
- **Clean Code & DRY:** Named constants (`LINEAR_INCREMENT_KG = 2.5`, `DELOAD_FACTOR = 0.90`, `WEIGHT_ROUNDING_STEP_KG = 2.5`, `EPLEY_DIVISOR = 30`), fail-fast validation, default throwing methods on `SessionState` so terminal states (`CompletedState`, `CancelledState`) avoid duplicated error boilerplate, and zero empty `catch` blocks.

### Design Patterns Used

| Pattern        | Problem                                                                                                                                                    | Why It Fits                                                                                                                                               | Where in the Code (Package / Classes)                                                                                                                                  |
| -------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Strategy**   | Progressive overload rules differ per training program (`LINEAR`, `DOUBLE_PROGRESSION`, `RPE_DELOAD`), and hardcoded `if/else` chains resist extension.    | Encapsulates each algorithm behind a single interface injected via `Map<ProgressionType, ProgressionStrategy>`, letting new methods follow OCP (0 edits). | `domain.progression`: `ProgressionStrategy`, `LinearProgressionStrategy`, `DoubleProgressionStrategy`, `RpeDeloadStrategy`                                             |
| **State**      | Valid session operations (`start`, `logSet`, `complete`, `cancel`) depend on the current lifecycle status and would otherwise duplicate checks everywhere. | Replaces scattered status conditionals with polymorphic state objects composed inside `WorkoutSession` via `SessionStateFactory`.                         | `domain.session`: `SessionState`, `PlannedState`, `InProgressState`, `CompletedState`, `CancelledState`, `SessionStateFactory`                                         |
| **Observer**   | Completing a workout triggers unrelated post-workout side effects (template weight progression vs. 1RM PR detection).                                      | Decouples `WorkoutSessionService.completeSession()` from independent reactions so new reactions attach without modifying session completion logic.        | `domain.observer.SessionCompletedObserver`; `service.observer`: `ProgressionTargetObserver`, `MilestoneDetectionObserver`                                              |
| **Repository** | Domain and service logic must stay decoupled from raw JDBC SQL and run offline in fast unit tests without Docker or PostgreSQL.                            | Hides persistence and SQL `VIEW` queries behind aggregate interfaces with swappable PostgreSQL and in-memory implementations wired in `AppMain`.          | `domain.repository`: `ExerciseRepository`, `TemplateRepository`, `SessionRepository`, `MilestoneRepository`, `AnalyticsRepository`; `data.postgres.*`; `data.memory.*` |

### 6.1A Domain Model Class Diagram

```mermaid
classDiagram
    class Exercise {
        -int exerciseId
        -String name
        -MuscleGroup muscleGroup
        -Equipment equipment
        -OffsetDateTime createdAt
    }

    class WorkoutTemplate {
        -int templateId
        -String name
        -ProgressionType progressionType
        -OffsetDateTime createdAt
        -List~TemplateExercise~ exercises
    }

    class TemplateExercise {
        -int templateId
        -int exerciseId
        -int sortOrder
        -int targetSets
        -int minReps
        -int maxReps
        -BigDecimal workingWeightKg
        +updateTargetWeight(BigDecimal newWeight) void
    }

    class WorkoutSession {
        -int sessionId
        -Integer templateId
        -String sessionName
        -SessionState state
        -OffsetDateTime createdAt
        -OffsetDateTime startedAt
        -OffsetDateTime completedAt
        -List~SetLog~ sets
        +getStatus() SessionStatus
        +start() void
        +logSet(SetLog set) void
        +ensureCanModifySets() void
        +complete() void
        +cancel() void
    }

    class SetLog {
        -int setId
        -int sessionId
        -int exerciseId
        -int setNumber
        -BigDecimal weightKg
        -int reps
        -BigDecimal rpe
        -OffsetDateTime loggedAt
        +estimateOneRepMax() BigDecimal
    }

    class SessionMilestone {
        -int milestoneId
        -int sessionId
        -int exerciseId
        -MilestoneType type
        -String message
        -OffsetDateTime createdAt
    }

    WorkoutTemplate *-- TemplateExercise
    TemplateExercise --> Exercise
    WorkoutSession *-- SetLog
    SetLog --> Exercise
    SessionMilestone --> WorkoutSession
    SessionMilestone --> Exercise
```

### 6.1B Observer & Progression Strategy

```mermaid
classDiagram
    class SessionCompletedObserver {
        <<interface>>
        +onSessionCompleted(WorkoutSession s) void
    }
    class ProgressionTargetObserver {
        -TemplateRepository templateRepo
        -MilestoneRepository milestoneRepo
        -Map~ProgressionType, ProgressionStrategy~ strategies
    }
    class MilestoneDetectionObserver {
        -SessionRepository sessionRepo
        -MilestoneRepository milestoneRepo
    }

    class ProgressionStrategy {
        <<interface>>
        +calculateNextWeight(TemplateExercise, List~SetLog~) BigDecimal
    }
    class LinearProgressionStrategy
    class DoubleProgressionStrategy
    class RpeDeloadStrategy

    SessionCompletedObserver <|.. ProgressionTargetObserver
    SessionCompletedObserver <|.. MilestoneDetectionObserver
    ProgressionTargetObserver --> ProgressionStrategy
    ProgressionStrategy <|.. LinearProgressionStrategy
    ProgressionStrategy <|.. DoubleProgressionStrategy
    ProgressionStrategy <|.. RpeDeloadStrategy
```

### 6.1C Session State & Analytics Interfaces

```mermaid
classDiagram
    class SessionState {
        <<interface>>
        +getStatus() SessionStatus
        +start(WorkoutSession s) void
        +ensureCanModifySets() void
        +complete(WorkoutSession s) void
        +cancel(WorkoutSession s) void
    }
    class PlannedState
    class InProgressState
    class CompletedState
    class CancelledState

    class AnalyticsService
    class AnalyticsRepository {
        <<interface>>
        +findExercisePrLeaderboard() List~ExercisePrRow~
        +findWeeklyMuscleVolume() List~WeeklyVolumeRow~
    }

    SessionState <|.. PlannedState
    SessionState <|.. InProgressState
    SessionState <|.. CompletedState
    SessionState <|.. CancelledState
    AnalyticsService --> AnalyticsRepository
```

### 6.2 State & Sequence Diagrams

```mermaid
stateDiagram-v2
    [*] --> PLANNED : create session (createdAt = now)
    PLANNED --> IN_PROGRESS : start()
    PLANNED --> CANCELLED : cancel()
    IN_PROGRESS --> IN_PROGRESS : logSet() / removeSet()
    IN_PROGRESS --> COMPLETED : complete()
    IN_PROGRESS --> CANCELLED : cancel()
    COMPLETED --> [*]
    CANCELLED --> [*]
```

```mermaid
sequenceDiagram
    autonumber
    participant Handler as SessionHandler<br/>(POST /complete)
    participant Service as WorkoutSession<br/>Service
    participant Session as WorkoutSession<br/>(State)
    participant ProgObs as Progression<br/>Observer
    participant PrObs as Milestone<br/>Observer
    participant Repo as Repositories

    Handler->>Service: completeSession(id)
    Service->>Repo: findByIdWithSets(id)
    Service->>Session: complete()
    Note over Session: 409 if not IN_PROGRESS
    Service->>Repo: save(session)
    Service->>ProgObs: onSessionCompleted(session)
    ProgObs->>Repo: updateWeight & saveMilestone
    Service->>PrObs: onSessionCompleted(session)
    PrObs->>Repo: findPrior1RM & savePR
    Service-->>Handler: 200 OK (session + milestones)
```

---

## 7. Database Schema & Indexes (PostgreSQL 18 — 3NF)

### 7.1 Phase 1 Schema Lock, 3NF Compliance & Planned SQL Views

Every table, column type, precision (`NUMERIC(6,2)`, `NUMERIC(3,1)`), `NOT NULL`/`NULL` rule, `DEFAULT`/identity generator, `CHECK` constraint, `ON DELETE` rule, `UNIQUE` key, and index is locked in the structured specifications below so that **Phase 2 (`db/setup.sql`)** can be generated directly with zero guesswork.

- **3NF Compliance:** No calculated totals (`best_1rm`, `total_sets`, `total_volume`) are stored in tables; they are calculated dynamically by SQL `VIEW`s.
- **Planned SQL Views:**
  1. `v_exercise_pr_leaderboard`: Uses a `CTE` over `COMPLETED` sessions with `s.weight_kg > 0` computing `CASE WHEN s.reps = 1 THEN s.weight_kg ELSE ROUND(s.weight_kg * (30 + s.reps) / 30.0, 2) END`, selects the **best set per `(session_id, exercise_id)`** via `ROW_NUMBER() OVER (PARTITION BY s.session_id, s.exercise_id ORDER BY est_1rm DESC, s.logged_at ASC) = 1`, and applies `RANK() OVER (PARTITION BY e.exercise_id ORDER BY est_1rm DESC, logged_at ASC)` so ranks `#1, #2, #3...` represent distinct workout performances rather than duplicate sets from the same session.
  2. `v_weekly_muscle_volume`: Uses CTEs for `muscle_groups` (`CHEST`, `BACK`, `LEGS`, `SHOULDERS`, `ARMS`, `CORE`) and `active_weeks` (distinct `DATE_TRUNC('week', s.logged_at)` from `COMPLETED` sessions, unioned with `DATE_TRUNC('week', CURRENT_TIMESTAMP)` so the current week is always present even on an empty database), `CROSS JOIN`s them, and `LEFT JOIN`s `COMPLETED` sets with `COUNT(set_id)` and `COALESCE(SUM(weight_kg * reps), 0)`—guaranteeing every week displays all 6 muscle groups with `0` sets/tonnage when unworked and eliminating `week_start = NULL`.

### 7.2 Entity-Relationship Diagram (Crow's Foot)

```mermaid
erDiagram
    EXERCISES ||--o{ TEMPLATE_EXERCISES : "included in"
    WORKOUT_TEMPLATES ||--o{ TEMPLATE_EXERCISES : "defines"
    WORKOUT_TEMPLATES ||--o{ WORKOUT_SESSIONS : "spawns"
    WORKOUT_SESSIONS ||--o{ SET_LOGS : "records"
    EXERCISES ||--o{ SET_LOGS : "performed in"
    WORKOUT_SESSIONS ||--o{ SESSION_MILESTONES : "triggers"
    EXERCISES ||--o{ SESSION_MILESTONES : "awarded for"

    EXERCISES {
        INT exercise_id PK "IDENTITY, NN"
        VARCHAR name UK "VARCHAR(120), NN, CHECK non-blank"
        VARCHAR muscle_group "VARCHAR(20), NN, CHECK enum"
        VARCHAR equipment "VARCHAR(20), NN, CHECK enum"
        TIMESTAMPTZ created_at "NN, DEFAULT CURRENT_TIMESTAMP"
    }

    WORKOUT_TEMPLATES {
        INT template_id PK "IDENTITY, NN"
        VARCHAR name UK "VARCHAR(120), NN, CHECK non-blank"
        VARCHAR progression_type "VARCHAR(24), NN, DEFAULT LINEAR"
        TIMESTAMPTZ created_at "NN, DEFAULT CURRENT_TIMESTAMP"
    }

    TEMPLATE_EXERCISES {
        INT template_id PK,FK "NN, ON DELETE CASCADE"
        INT exercise_id PK,FK "NN, ON DELETE RESTRICT"
        INT sort_order UK "NN, UQ(template_id, sort_order), CHECK >= 1"
        INT target_sets "NN, CHECK >= 1"
        INT min_reps "NN, CHECK >= 1"
        INT max_reps "NN, CHECK >= min_reps"
        NUMERIC working_weight_kg "NUMERIC(6,2), NN, DEFAULT 0.00, CHECK >= 0"
    }

    WORKOUT_SESSIONS {
        INT session_id PK "IDENTITY, NN"
        INT template_id FK "NULL, DEFAULT NULL, ON DELETE SET NULL"
        VARCHAR session_name "VARCHAR(120), NN, CHECK non-blank"
        VARCHAR status "VARCHAR(16), NN, DEFAULT PLANNED"
        TIMESTAMPTZ created_at "NN, DEFAULT CURRENT_TIMESTAMP"
        TIMESTAMPTZ started_at "NULL, DEFAULT NULL"
        TIMESTAMPTZ completed_at "NULL, DEFAULT NULL, CHECK >= started_at"
    }

    SET_LOGS {
        INT set_id PK "IDENTITY, NN"
        INT session_id FK,UK "NN, UQ(session_id, exercise_id, set_number), ON DELETE CASCADE"
        INT exercise_id FK,UK "NN, UQ(session_id, exercise_id, set_number), ON DELETE RESTRICT"
        INT set_number UK "NN, UQ(session_id, exercise_id, set_number), CHECK >= 1"
        NUMERIC weight_kg "NUMERIC(6,2), NN, CHECK >= 0"
        INT reps "NN, CHECK >= 1"
        NUMERIC rpe "NUMERIC(3,1), NN, CHECK 1.0..10.0"
        TIMESTAMPTZ logged_at "NN, DEFAULT CURRENT_TIMESTAMP"
    }

    SESSION_MILESTONES {
        INT milestone_id PK "IDENTITY, NN"
        INT session_id FK,UK "NN, UQ(session_id, exercise_id, milestone_type), ON DELETE CASCADE"
        INT exercise_id FK,UK "NN, UQ(session_id, exercise_id, milestone_type), ON DELETE RESTRICT"
        VARCHAR milestone_type UK "VARCHAR(24), NN, UQ(session_id, exercise_id, milestone_type)"
        VARCHAR message "VARCHAR(255), NN, CHECK non-blank"
        TIMESTAMPTZ created_at "NN, DEFAULT CURRENT_TIMESTAMP"
    }
```

### 7.3 Structured Table Definitions

> **Legend:** `PK` = Primary Key · `PK*` = Composite Primary Key member · `FK` = Foreign Key · `UQ` = Unique · `UQ*` = Composite Unique Key member · `NN` = `NOT NULL` · `NULL` = Nullable · `-` = No SQL default (value required on `INSERT`)

#### `exercises`

| Column         | Type           | Constraints | Default / Generation           | Checks & References                                                                   |
| :------------- | :------------- | :---------- | :----------------------------- | :------------------------------------------------------------------------------------ |
| `exercise_id`  | `INTEGER`      | `PK, NN`    | `GENERATED ALWAYS AS IDENTITY` | `-`                                                                                   |
| `name`         | `VARCHAR(120)` | `UQ, NN`    | `-`                            | `CHECK (LENGTH(BTRIM(name)) > 0)`                                                     |
| `muscle_group` | `VARCHAR(20)`  | `NN`        | `-`                            | `CHECK (muscle_group IN ('CHEST', 'BACK', 'LEGS',`<br>`'SHOULDERS', 'ARMS', 'CORE'))` |
| `equipment`    | `VARCHAR(20)`  | `NN`        | `-`                            | `CHECK (equipment IN ('BARBELL', 'DUMBBELL',`<br>`'MACHINE', 'CABLE', 'BODYWEIGHT'))` |
| `created_at`   | `TIMESTAMPTZ`  | `NN`        | `CURRENT_TIMESTAMP`            | `-`                                                                                   |

#### `workout_templates`

| Column             | Type           | Constraints | Default / Generation           | Checks & References                                                               |
| :----------------- | :------------- | :---------- | :----------------------------- | :-------------------------------------------------------------------------------- |
| `template_id`      | `INTEGER`      | `PK, NN`    | `GENERATED ALWAYS AS IDENTITY` | `-`                                                                               |
| `name`             | `VARCHAR(120)` | `UQ, NN`    | `-`                            | `CHECK (LENGTH(BTRIM(name)) > 0)`                                                 |
| `progression_type` | `VARCHAR(24)`  | `NN`        | `'LINEAR'`                     | `CHECK (progression_type IN ('LINEAR',`<br>`'DOUBLE_PROGRESSION', 'RPE_DELOAD'))` |
| `created_at`       | `TIMESTAMPTZ`  | `NN`        | `CURRENT_TIMESTAMP`            | `-`                                                                               |

#### `template_exercises`

| Column              | Type           | Constraints        | Default / Generation | Checks & References                                |
| :------------------ | :------------- | :----------------- | :------------------- | :------------------------------------------------- |
| `template_id`       | `INTEGER`      | `PK*, FK, UQ*, NN` | `-`                  | `workout_templates(template_id) ON DELETE CASCADE` |
| `exercise_id`       | `INTEGER`      | `PK*, FK, NN`      | `-`                  | `exercises(exercise_id) ON DELETE RESTRICT`        |
| `sort_order`        | `INTEGER`      | `UQ*, NN`          | `-`                  | `CHECK (sort_order >= 1)`                          |
| `target_sets`       | `INTEGER`      | `NN`               | `-`                  | `CHECK (target_sets >= 1)`                         |
| `min_reps`          | `INTEGER`      | `NN`               | `-`                  | `CHECK (min_reps >= 1)`                            |
| `max_reps`          | `INTEGER`      | `NN`               | `-`                  | `CHECK (max_reps >= min_reps)`                     |
| `working_weight_kg` | `NUMERIC(6,2)` | `NN`               | `0.00`               | `CHECK (working_weight_kg >= 0)`                   |

- **Composite Constraints:** `PRIMARY KEY (template_id, exercise_id)` (`PK*`) prevents duplicate exercises in a template; `UNIQUE (template_id, sort_order)` (`UQ*`) enforces unambiguous exercise ordering.

#### `workout_sessions`

| Column         | Type           | Constraints | Default / Generation           | Checks & References                                                                                 |
| :------------- | :------------- | :---------- | :----------------------------- | :-------------------------------------------------------------------------------------------------- |
| `session_id`   | `INTEGER`      | `PK, NN`    | `GENERATED ALWAYS AS IDENTITY` | `-`                                                                                                 |
| `template_id`  | `INTEGER`      | `FK, NULL`  | `NULL`                         | `workout_templates(template_id) ON DELETE SET NULL`                                                 |
| `session_name` | `VARCHAR(120)` | `NN`        | `-`                            | `CHECK (LENGTH(BTRIM(session_name)) > 0)`                                                           |
| `status`       | `VARCHAR(16)`  | `NN`        | `'PLANNED'`                    | `CHECK (status IN ('PLANNED', 'IN_PROGRESS',`<br>`'COMPLETED', 'CANCELLED'))`                       |
| `created_at`   | `TIMESTAMPTZ`  | `NN`        | `CURRENT_TIMESTAMP`            | `-`                                                                                                 |
| `started_at`   | `TIMESTAMPTZ`  | `NULL`      | `NULL`                         | `-`                                                                                                 |
| `completed_at` | `TIMESTAMPTZ`  | `NULL`      | `NULL`                         | `CHECK (completed_at IS NULL OR`<br>`(started_at IS NOT NULL AND`<br>`completed_at >= started_at))` |

- **Table Lifecycle Check:** Ensures DB timestamps always match `SessionState` transitions:
  ```sql
  CHECK (
    (status = 'PLANNED'     AND started_at IS NULL     AND completed_at IS NULL) OR
    (status = 'IN_PROGRESS' AND started_at IS NOT NULL AND completed_at IS NULL) OR
    (status = 'COMPLETED'   AND started_at IS NOT NULL AND completed_at IS NOT NULL
                            AND completed_at >= started_at) OR
    (status = 'CANCELLED'   AND completed_at IS NULL)
  )
  ```

#### `set_logs`

| Column        | Type           | Constraints   | Default / Generation           | Checks & References                              |
| :------------ | :------------- | :------------ | :----------------------------- | :----------------------------------------------- |
| `set_id`      | `INTEGER`      | `PK, NN`      | `GENERATED ALWAYS AS IDENTITY` | `-`                                              |
| `session_id`  | `INTEGER`      | `FK, UQ*, NN` | `-`                            | `workout_sessions(session_id) ON DELETE CASCADE` |
| `exercise_id` | `INTEGER`      | `FK, UQ*, NN` | `-`                            | `exercises(exercise_id) ON DELETE RESTRICT`      |
| `set_number`  | `INTEGER`      | `UQ*, NN`     | `-`                            | `CHECK (set_number >= 1)`                        |
| `weight_kg`   | `NUMERIC(6,2)` | `NN`          | `-`                            | `CHECK (weight_kg >= 0)`                         |
| `reps`        | `INTEGER`      | `NN`          | `-`                            | `CHECK (reps >= 1)`                              |
| `rpe`         | `NUMERIC(3,1)` | `NN`          | `-`                            | `CHECK (rpe >= 1.0 AND rpe <= 10.0)`             |
| `logged_at`   | `TIMESTAMPTZ`  | `NN`          | `CURRENT_TIMESTAMP`            | `-`                                              |

- **Composite Constraints:** `UNIQUE (session_id, exercise_id, set_number)` (`UQ*`) prevents per-exercise set-number collisions inside a session.

#### `session_milestones`

| Column           | Type           | Constraints   | Default / Generation           | Checks & References                                                                         |
| :--------------- | :------------- | :------------ | :----------------------------- | :------------------------------------------------------------------------------------------ |
| `milestone_id`   | `INTEGER`      | `PK, NN`      | `GENERATED ALWAYS AS IDENTITY` | `-`                                                                                         |
| `session_id`     | `INTEGER`      | `FK, UQ*, NN` | `-`                            | `workout_sessions(session_id) ON DELETE CASCADE`                                            |
| `exercise_id`    | `INTEGER`      | `FK, UQ*, NN` | `-`                            | `exercises(exercise_id) ON DELETE RESTRICT`                                                 |
| `milestone_type` | `VARCHAR(24)`  | `UQ*, NN`     | `-`                            | `CHECK (milestone_type IN ('NEW_EST_1RM_PR',`<br>`'TARGET_WEIGHT_UP', 'DELOAD_TRIGGERED'))` |
| `message`        | `VARCHAR(255)` | `NN`          | `-`                            | `CHECK (LENGTH(BTRIM(message)) > 0)`                                                        |
| `created_at`     | `TIMESTAMPTZ`  | `NN`          | `CURRENT_TIMESTAMP`            | `-`                                                                                         |

- **Composite Constraints:** `UNIQUE (session_id, exercise_id, milestone_type)` (`UQ*`) enforces at most one milestone of each type (`NEW_EST_1RM_PR`, `TARGET_WEIGHT_UP`, `DELOAD_TRIGGERED`) per exercise per session, guaranteeing idempotent observer persistence.

### 7.4 Database Indexes

PostgreSQL automatically creates B-tree indexes for all `PRIMARY KEY` and `UNIQUE` constraints (`exercises(exercise_id)`, `exercises(name)`, `workout_templates(template_id)`, `workout_templates(name)`, `template_exercises(template_id, exercise_id)`, `template_exercises(template_id, sort_order)`, `workout_sessions(session_id)`, `set_logs(set_id)`, `set_logs(session_id, exercise_id, set_number)`, `session_milestones(milestone_id)`, and `session_milestones(session_id, exercise_id, milestone_type)`), but **does not** automatically index foreign keys or filter/sort columns.

The following explicit B-tree indexes cover every foreign key and core query path:

| Index Name                               | Table                | Indexed Columns             | Purpose                                                                                                                                                                                         |
| :--------------------------------------- | :------------------- | :-------------------------- | :---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `idx_template_exercises_exercise_id`     | `template_exercises` | `(exercise_id)`             | Foreign-key `ON DELETE RESTRICT` validation and `existsByExerciseId` pre-check when deleting an exercise (not covered by PK `(template_id, exercise_id)`).                                      |
| `idx_workout_sessions_template_id`       | `workout_sessions`   | `(template_id)`             | Foreign-key `ON DELETE SET NULL` enforcement when deleting a template and lookup of sessions created from a template.                                                                           |
| `idx_workout_sessions_status_created_at` | `workout_sessions`   | `(status, created_at DESC)` | Filter sessions by `status` (`COMPLETED` in views & `MilestoneDetectionObserver`, `PLANNED`/`IN_PROGRESS` in UI) and order workouts newest-first without an extra sort.                         |
| `idx_set_logs_session_id_logged_at`      | `set_logs`           | `(session_id, logged_at)`   | Foreign-key `ON DELETE CASCADE` when deleting a session and chronological retrieval of sets (`GET /api/sessions/{id}`) independent of the `(session_id, exercise_id, set_number)` unique index. |
| `idx_set_logs_exercise_id_session_id`    | `set_logs`           | `(exercise_id, session_id)` | Foreign-key `ON DELETE RESTRICT` validation when deleting an exercise, per-exercise 1RM ranking (`v_exercise_pr_leaderboard`), and prior PR lookups (`session_id <> current`).                  |
| `idx_set_logs_logged_at`                 | `set_logs`           | `(logged_at)`               | Supports `DATE_TRUNC('week', logged_at)` active-week discovery and grouping in `v_weekly_muscle_volume`.                                                                                        |
| `idx_session_milestones_session_id`      | `session_milestones` | `(session_id, created_at)`  | Fast retrieval of a session's milestones (`GET /api/sessions/{id}`, `POST /complete`) and `ON DELETE CASCADE` on session deletion.                                                              |
| `idx_session_milestones_exercise_id`     | `session_milestones` | `(exercise_id)`             | Foreign-key `ON DELETE RESTRICT` validation when checking whether an exercise has historical milestones before deletion.                                                                        |

---

## 8. Planned REST API Endpoints

| Method               | Endpoint                          | Description                                                                                                                         |
| -------------------- | --------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| `GET / POST`         | `/api/exercises`                  | List all exercises / create a new exercise                                                                                          |
| `PUT / DELETE`       | `/api/exercises/{id}`             | Edit exercise / delete exercise (`409 Conflict` if referenced in template, set, or milestone — `RESTRICT`)                          |
| `GET / POST`         | `/api/templates`                  | List templates / create a workout template with progression type & items (`400` on duplicate `exerciseId`)                          |
| `GET / PUT / DELETE` | `/api/templates/{id}`             | Inspect, replace template exercises (transactional, `400` on duplicates), or delete template (`CASCADE` items, `SET NULL` sessions) |
| `GET / POST`         | `/api/sessions`                   | List sessions (ordered by `created_at DESC`) / create a new session in `PLANNED` status                                             |
| `GET`                | `/api/sessions/{id}`              | Get session details (`createdAt`, `startedAt`, `completedAt`), `templateTargets` (if linked), ordered `sets`, and `milestones`      |
| `POST`               | `/api/sessions/{id}/start`        | Transition `PLANNED → IN_PROGRESS`                                                                                                  |
| `POST`               | `/api/sessions/{id}/cancel`       | Transition `PLANNED` or `IN_PROGRESS → CANCELLED`                                                                                   |
| `POST`               | `/api/sessions/{id}/sets`         | Log a set (`weightKg`, `reps`, `rpe`; backend assigns `setNumber`) — `IN_PROGRESS` only                                             |
| `DELETE`             | `/api/sessions/{id}/sets/{setId}` | Delete a mistyped set belonging to `{id}` (`404` if mismatched) — `IN_PROGRESS` only                                                |
| `POST`               | `/api/sessions/{id}/complete`     | Complete session (`COMPLETED`), notify observers, return session + newly generated milestones                                       |
| `GET`                | `/api/analytics/prs`              | Return Estimated 1RM PR leaderboard via `AnalyticsService` (`v_exercise_pr_leaderboard`)                                            |
| `GET`                | `/api/analytics/volume`           | Return weekly muscle-group volume via `AnalyticsService` (`v_weekly_muscle_volume`)                                                 |

---

## 9. Testing Strategy, Build Setup, Documentation & Defence Readiness

### Unit Testing (`JUnit 5` + `InMemory*Repository`)

Business logic runs anywhere without Docker or PostgreSQL via one command:

- `createSession_initializesPlannedStatusWithCreatedAtAndNullStartedCompletedTimestamps()`
- `completeSession_linearTargetMet_increasesWorkingWeightAndCreatesMilestone()`
- `completeSession_linearWithMissedSetsOrHighRpe_keepsWeightUnchanged()`
- `completeSession_doubleProgressionPartialMaxReps_keepsWeightFixed()`
- `completeSession_rpeDeloadBands_increasesAtLowRpeHoldsAtMidDeloadsAndRoundsAtHighRpe()`
- `completeSession_skippedTemplateExerciseWithZeroSets_leavesWeightUnchangedAndNoDeloadMilestone()`
- `completeSession_zeroKgBodyweightOrMinimumPlateDeload_skipsPrAndNoOpDeloadMilestone()`
- `logOrDeleteSet_whenSessionCompletedOrCancelled_throwsInvalidSessionStateException()`
- `completeSession_whenAlreadyCompletedOrCancelled_throwsInvalidSessionStateException()`
- `logSet_withNegativeWeightOrOutOfRangeRpe_throwsIllegalArgumentException()`
- `deleteSet_belongingToDifferentSession_throwsNotFoundException()`
- `updateTemplate_withDuplicateExerciseId_throwsIllegalArgumentException()`
- `completeSession_multipleBeatingSetsInSameSession_createsSingleBestPrMilestone()`
- `completeSession_outOfOrderSessionIds_comparesAgainstCompletedSessionsExcludingCurrent()`
- `deleteExercise_whenReferencedInTemplateSetOrMilestone_throwsConflictException()`

### Quick Start Commands (Fresh Clone)

- **Run unit tests (no database required):**
  ```bash
  mvn test
  ```
- **Run full application with PostgreSQL + Nginx (auto-initializes schema from Phase 2 `db/setup.sql`):**
  ```bash
  cp .env.example .env && docker compose up --build
  ```
- **Rocky Linux VM Firewall (ВОТ):**
  - Open only `22/tcp` (SSH) and `80/tcp` (HTTP via Nginx) in `firewalld`; PostgreSQL `:5432` and backend `:8080` stay isolated inside `setforge-net`.

### Repository Hygiene, `README.md` & Git Workflow

- `.gitignore` excludes `.env`, `target/`, `.idea/`, `*.iml`, `.vscode/`, and `.DS_Store`. `.env.example` provides non-secret local defaults; no DB passwords are committed in `docker-compose.yml` or Java code.
- `README.md` includes: project overview, exact build/run/test commands (including Rocky Linux deployment verification), both architecture diagrams (Layer Diagram + Deployment Diagram), and for every design pattern its **problem, pattern name, why it fits, and exact package/class location**.
- Commits follow incremental layer/feature steps (`docs:`, `feat(db):`, `feat(domain):`, `feat(service):`, `feat(web):`, `test:`).

### Chosen vs. Rejected Decisions

| Decision              | Chosen                                                                                          | Rejected & Why                                                                                                                                     |
| --------------------- | ----------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Database Access**   | Repository interfaces (`Exercise`, `Template`, `Session`, `Milestone`, `Analytics`) + raw JDBC  | Direct SQL in handlers/services breaks layering and makes offline unit tests impossible.                                                           |
| **Analytics & Stats** | PostgreSQL `VIEW`s (`CTE`, `ROW_NUMBER()`, `RANK()`, `CROSS JOIN`) behind `AnalyticsRepository` | Duplicating `best_1rm` or `total_volume` columns breaks 3NF and causes update anomalies.                                                           |
| **Extensibility**     | Constructor-injected `Map<ProgressionType, ProgressionStrategy>` + `State` + `Observer`         | `new Strategy()` inside observers or giant `if/else` managers violates OCP & DI.                                                                   |
| **Web Stack**         | Plain Java 25 `HttpServer` + instantiable `JsonHttpHelper` + Vanilla JS                         | Heavy frameworks hide wiring; raw `HttpExchange` without a shared helper duplicates error handling, while static utility classes hurt testability. |

### "What If?" Requirement Change Readiness (Defence Prep)

- **What if we add a 4th progression method (e.g., Wave Loading / Percentage)?**  
  Add one enum value in `ProgressionType` and one new class implementing `ProgressionStrategy`, then register it in `AppMain`. `WorkoutSessionService` and `ProgressionTargetObserver` require **0 edits** (OCP).
- **What if we replace PostgreSQL with SQLite or JSON file storage?**  
  Implement the 5 `*Repository` interfaces in a new `data.sqlite` or `data.json` package and swap the constructors in `AppMain`. Zero changes in `web/`, `service/`, or `domain/`.
- **What if user accounts are added later?**  
  Add a `users` table and `user_id` FK on `exercises`, `workout_templates`, and `workout_sessions`, plus an auth filter/handler in `web/`. All progression math, session state transitions, and observers remain untouched.
