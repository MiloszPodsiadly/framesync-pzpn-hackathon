# FrameSync — FS-001: Competition Planning Workspace

**Kickoff Prompt Pack | 9 grudnia 2026 | PZPN Innovation Hub Hackathon — S1**

> Football Scheduling & Optimization Platform  
> One season. Every fixture. In sync.

## 0. Jak korzystać z paczki

W repozytorium FrameSync uruchom Codexa i podawaj prompty 00–09 kolejno, w tym samym branchu. Każdy prompt jest zadaniem implementacyjnym, nie prośbą o sam plan. Po każdym etapie sprawdź raport i wynik testów. Nie przechodź dalej z niedziałającą funkcją krytyczną. Nie publikuj zmian ani nie merguj automatycznie. Jeśli repo już istnieje, zachowaj jego historię i wartościowe pliki; nie zakładaj, że jest puste.

```powershell
 git status
 git branch --show-current
 git switch -c FS-001-competition-planning-workspace
```

Ostatnia komenda tylko jeśli branch jeszcze nie istnieje i bieżąca baza jest właściwa; w przeciwnym razie przełącz się na istniejący branch. Nie resetuj zmian użytkownika.

## 1. Kontrakt biznesowy brancha

FrameSync ma wspierać organizatorów Ekstraklasy, 1. Ligi i 2. Ligi w planowaniu terminarzy z uwzględnieniem regulaminów, potrzeb klubów, logistyki i mediów, w tym PZPN+. Docelowy zakres sezonu zasadniczego: 54 drużyny, 918 spotkań, 102 kolejki ligowe. FS-001 dostarcza małą, realnie działającą pionową ścieżkę produktu: **4 fikcyjne drużyny, 6 kolejek, 12 spotkań, 3 mecze domowe i 3 wyjazdowe dla każdej drużyny**.

Na ekranie widnieją trzy docelowe ligi jako katalog zakresu produktu, z jasnym statusem braku danych sezonowych. Jedynie odrębne rozgrywki demonstracyjne mają aktywny sezon i dane do planowania. Nie przypisujemy fikcyjnych klubów do rzeczywistej ligi. Nie deklarujemy integracji z PZPN ani zgodności ze wszystkimi regulaminami.

Główny przepływ: wybór demo → generowanie → realne obliczenia CP-SAT → niezależna walidacja → transakcyjny zapis → kalendarz → odświeżenie przeglądarki bez utraty danych. Dodatkowy dowód użyteczności: blokada stadionu eliminuje jeden z terminów i solver musi wybrać inny. Celowo niewykonalny zestaw danych nie może utworzyć poprawnego terminarza.

### Decyzje techniczne

| Obszar | Standard |
|---|---|
| Backend | Java 25 LTS, Spring Boot 4.x, Spring MVC, Gradle Kotlin DSL |
| Silnik | Double Round-Robin + Google OR-Tools CP-SAT (Java/JNI) |
| Baza | PostgreSQL 19, Spring JDBC/JdbcClient, Flyway |
| Frontend | React, TypeScript strict, Vite, pnpm, React Router, TanStack Query |
| UI | Tailwind CSS, shadcn/ui (tylko potrzebne komponenty), Lucide |
| API | REST `/api/v1`, OpenAPI, JSON, Problem Details |
| Runtime | Docker Compose, Nginx, backend JVM na bazie glibc |
| Testy | JUnit, AssertJ, Testcontainers, Vitest, Testing Library, Playwright |
| CI | GitHub Actions, przypięte zależności, brak pomijania testów |

Preferuj stabilne kompatybilne wersje i oficjalne repozytoria. Zweryfikuj Spring Boot, Gradle (również JVM uruchamiającą Gradle), OR-Tools, Flyway z PostgreSQL 19, sterownik JDBC, Testcontainers, Node LTS i pnpm. Nie zgaduj numerów wersji. Nie podmieniaj uzgodnionego stacku bez zgłoszenia blokera. PostgreSQL 19 ma oficjalne wydanie; zgodność reszty zestawu jest zadaniem implementacyjnym. Nie używaj H2 w zastępstwie testów PostgreSQL. PostGIS, mapy i biblioteki wykresów dopiero gdy powstanie funkcjonalność, która ich potrzebuje.

## 2. Prompt 00 — Project kickoff & implementation contract

```text
Jesteś głównym inżynierem FrameSync — Football Scheduling & Optimization Platform, przygotowywanej do PZPN Innovation Hub Hackathon 2026, S1 Rethinking the Match Schedule. Pracujesz nad FS-001 — Competition Planning Workspace.

Zbadaj repozytorium, branch, lokalne instrukcje AGENTS.md, narzędzia i istniejące pliki. Zachowaj pracę użytkownika. Przyjmij kontrakt z sekcji 1 tej paczki oraz poniższe granice architektoniczne. Jeżeli pełna paczka nie jest w kontekście, poproś o jej udostępnienie zamiast zgadywać scope; przy pracy z tym plikiem używaj jego treści.

Repo: backend/{domain,application,scheduling-engine,infrastructure,bootstrap}, frontend, datasets/demo, docs, infrastructure/docker, scripts, .github/workflows, compose.yaml, README.md, .env.example. Nie twórz pustych modułów ani fikcyjnych adapterów. Jeden backend i jedna baza.

Kierunek zależności: domain -> brak modułów wewnętrznych; application -> domain; scheduling-engine -> domain + application (port solvera); infrastructure -> domain + application (porty repozytoriów); bootstrap -> pozostałe. Domena bez Spring, SQL, JSON i OR-Tools. Engine bez Spring i JDBC. DTO HTTP nie są domeną ani wierszami SQL. Walidator wyniku nie może polegać na modelu matematycznym ani statusie solvera. Nie dodawaj mikroserwisów, Kafki, Redisa, Kubernetes, SSO, RBAC, audytu, AI generatywnej, realnego klienta PZPN ani modułów przyszłości jako pustych szkieletów.

Sprawdź oficjalne źródła wersji, dostępność zależności i obrazów, zwłaszcza OR-Tools JNI na Linux amd64 w kontenerze oraz PostgreSQL 19/Flyway. Ustal i zapisz dokładny zestaw wersji. Przygotuj krótkie AGENTS.md, jeśli brak (nie nadpisuj istniejących instrukcji), docs/architecture.md oraz docs/branch-scope.md z zakresem, granicami, kryteriami akceptacji i listą otwartych kwestii. To krótkie dokumenty robocze, nie osobny projekt dokumentacyjny.

Nie wykonuj push, merge, force, reset ani destrukcyjnych operacji. Po wykonaniu pokaż zmienione pliki, decyzje, faktycznie przeprowadzone sprawdzenia i blokery. Nie raportuj PASS bez wykonania.
```

## 3. Prompt 01 — Platform foundation & native solver smoke test

```text
Zaimplementuj uruchamialny fundament FS-001 zgodnie z kontraktem. Gradle multi-project z Kotlin DSL i wrapperem (gradlew + gradlew.bat); Java toolchain 25; Spring Boot plugin tylko w bootstrap. Wspólne wersje zależności, Maven Central, brak wersji dynamicznych i SNAPSHOT. Przypnij zależności i stosuj locki tam, gdzie jest to uzasadnione. Ustal kompatybilny formatter/linter i test JUnit. Zadbaj o pliki .gitignore, .gitattributes i .dockerignore. Nie zmieniaj licencji bez decyzji właściciela.

Stwórz Spring Boot z Actuator (tylko health publicznie), konfiguracją przez zmienne środowiskowe oraz PostgreSQL/Flyway. Przygotuj początkowe obrazy Docker (multi-stage, Linux glibc, runtime non-root dla backendu, bez kompilatorów w runtime). Nie używaj Alpine dla backendu JNI bez dowodu kompatybilności. PostgreSQL z trwałym wolumenem, healthcheck, brak publicznego portu DB domyślnie. Backend nie musi być wystawiony na hosta; finalnie frontend/Nginx reverse proxy /api. Lokalny port web 8080, dostęp tylko przez 127.0.0.1. .env.example bez sekretów; wygodny lokalny setup udokumentuj.

W scheduling-engine dodaj rzeczywisty smoke test OR-Tools: załaduj biblioteki natywne przez oficjalny mechanizm, rozwiąż mały model CP-SAT (np. x + y = 1, maksymalizuj x), sprawdź status i konkretne wartości x=1,y=0. Dodaj również mały model sprzeczny i sprawdź INFEASIBLE. Wymuś uruchomienie testu na Linux CI oraz wykonanie smoke testu w docelowym obrazie runtime, nie tylko na hoście lub w obrazie build. Może to być osobny jawny tryb CLI/argument smoke bez uruchamiania serwera. Nie dodawaj publicznego endpointu diagnostycznego ani fallbacku udającego solver. Native load failure ma być czytelnym błędem.

Uruchom rzeczywisty build i testy, zweryfikuj konfigurację Compose, połączenie z PostgreSQL, migracje i health. Jeśli środowisko nie umożliwia Dockera, zgłoś BLOCKED, nie pomijaj testów przez warunki, które zazielenią CI. Zakończ raportem komend i wyników.
```

## 4. Prompt 02 — Football domain & demonstration dataset

```text
Zaprojektuj minimalną domenę potrzebną do działającego FS-001. Użyj Java records/value objects, niemutowalnych kolekcji, jawnych invariantów. Nie twórz wielkiej hierarchii abstrakcji ani ogólnego DSL reguł. Wydziel typy identyfikatorów. Model ma być naturalnie rozszerzalny na 3 ligi, wiele sezonów i drużyny rezerw, ale nie implementuj jeszcze pełnego systemu zarządzania.

Minimalne obiekty: Competition, Season, CompetitionSeason, Club, Team, Participation, Venue, TeamVenue, Round, RoundWindow, Fixture, MatchAssignment, Schedule, PlanningProblem, VenueUnavailability, SchedulingResult, ValidationReport. Dopuszczalny sensowny podział value objects zamiast encji. Club != Team; Fixture != MatchAssignment; Round != kickoff. Stable ID spotkania jest niezależne od daty i kolejki (w ramach sezonu, home/away; nie twórz nowego ID dla tej samej pary kierunkowej przy regeneracji). Nie generuj losowego identyfikatora przy każdym odczycie. W domenie waliduj m.in. różne team ID gospodarza i gościa, uczestnictwo obu w tej samej edycji, jednoznaczne identyfikatory, sensowne zakresy czasowe. Domena ma reprezentować wiele lig bez globalnego założenia 4 drużyn.

Dane: trzy rekordy katalogowe EKSTRAKLASA, FIRST_LEAGUE, SECOND_LEAGUE bez fikcyjnych składów + osobne DEMO_LEAGUE. Jeden demonstracyjny sezon z 4 fikcyjnymi klubami i drużynami, 4 stadionami, 6 kolejkami i co najmniej dwoma możliwymi slotami na kolejkę; zaplanuj sobotę/niedzielę w każdym z sześciu kolejnych tygodni w 2027, w Europe/Warsaw. Jawnie DEMO/SIMULATED. Dane muszą być powtarzalne, z deterministycznymi ID. Zdefiniuj czas zajętości stadionu jako konfigurowalny parametr demo (np. 120 minut od kickoff, zero dodatkowych buforów); nie przedstawiaj go jako przepis PZPN. Blokada stadionu w przedziale półotwartym [start,end) ma wykluczać nakładające się przedziały zajętości, nie tylko moment startu. Domyślna strefa biznesowa Europe/Warsaw; kickoff jako Instant; API ISO 8601 z offsetem/Z. Sloty wyprowadzaj z jawnej konfiguracji czasu lokalnego, obsłuż niejednoznaczne/nieistniejące czasy lub odrzuć je z czytelną walidacją.

Przygotuj migracje Flyway i demonstracyjny seed (włączany profilem/konfiguracją demo w Compose). Dane rzeczywiste nie są potrzebne w tym branchu. Seed nie może duplikować ani resetować wygenerowanych terminarzy przy restarcie. Flyway schema bez mieszania z automatycznym DDL ORM. Zaimplementuj repozytoria JDBC dla odczytu kompletnego problemu planistycznego i katalogu rozgrywek; poprawne FK, unique i check constraints, indeksy dla rzeczywistych zapytań. Zachowaj scope sezonu w relacjach. Nie rób zbędnych tabel pod audyt, SSO czy role.

Dodaj testy domenowe, granic przedziałów oraz test integracyjny seed/migracji na rzeczywistym PostgreSQL. Przygotuj testową fabrykę danych także dla 6 i 18 drużyn bez wczytywania całego Springa. Zwróć raport oraz informację, jak odróżniane są dane demo od rzeczywistych lig.
```

## 5. Prompt 03 — Scheduling core: generate real fixtures and solve

```text
Zaimplementuj właściwy silnik FS-001 w scheduling-engine. Jego publiczny kontrakt pochodzi z application i przyjmuje kompletny immutable PlanningProblem; zwraca typowany SchedulingResult. Bez Spring, HTTP, JDBC, odczytów z dysku ani połączeń zewnętrznych. Nie importuj klas OR-Tools do domeny/portu. Nie implementuj jeszcze OPTIMIZE ani REPAIR jako pustych metod. Przyszłe rozszerzenie ma być naturalne, nie hipotetyczne.

1. FixtureGenerator: Double Round-Robin dla parzystej liczby drużyn >= 2. Każda uporządkowana para występuje dokładnie raz. Dla 4 drużyn 12 spotkań, 6 kolejek, po 2 spotkania w kolejce; dla 18 drużyn 306, 34, 9. Dla nieparzystych składów na razie jawny błąd unsupported, nie cichy błąd algorytmu. Stabilna kolejność i ID. Algorytm circle method może tworzyć początkowe hinty, ale nie zamrażaj ich jako jedynego przydziału.
2. CandidateGenerator: dopuszczalne kombinacje fixture/round/kickoff/venue dla stadionu gospodarza. Odrzuć kandydatów poza oknem kolejki i nakładających się na blokadę stadionu. Uwzględnij pełny przedział zajętości stadionu i meczu. Przy pustej domenie kandydata zwróć konkretną diagnostykę. Nie usuwaj kandydatów tylko dlatego, że różnią się od pierwotnego hintu. W FS-001 używaj jednego nominalnego stadionu dla drużyny, wspólne stadion ID jest dopuszczalne w testach.
3. CP-SAT: zmienna bool dla kandydata; exactly one dla fixture; exactly one mecz każdej drużyny w każdej kolejce; pierwsza połowa sezonu zawiera jeden mecz każdej nieuporządkowanej pary, druga zawiera rewanż (reguła demonstracyjna, nie deklaracja PZPN). Brak nakładających się przedziałów dla drużyny i stadionu. Możesz użyć konfliktów par kandydatów albo optional intervals/NoOverlap; wybierz prosty i poprawny model, z grupowaniem według zasobów. Przyjmij kolejkę jako porządek niezależny od czasu. Hints nie są ograniczeniami. Nie redukuj modelu wyłącznie do przypisywania z góry gotowych par kolejkom bez realnej możliwości wyboru. Dla demonstracji nie jest wymagana rozbudowana funkcja celu; poprawność i realny solve wystarczają.
4. Runtime: jawny konfigurowalny wall-clock limit, np. 10 sekund dla demo, mała liczba workerów (testy: 1), seed dla testów. Ogranicz liczbę aktywnych wywołań przez warstwę aplikacyjną. Statusy solvera: OPTIMAL, FEASIBLE, INFEASIBLE, UNKNOWN, MODEL_INVALID; brak rozwiązania z UNKNOWN nie jest dowodem niewykonalności. Nie odczytuj wartości zmiennych dla statusów bez rozwiązania. Obsłuż błędy inicjalizacji JNI bez cichego fallbacku. Jeżeli model sprawdza jedynie wykonalność, status OPTIMAL nie oznacza najlepszej sportowo jakości. Zwróć liczbę kandydatów, czas solvera oraz status i komunikaty; nie wymyślaj score.
5. Testy: prawdziwy solve demo (12), wszystkie własności generatora dla 2/4/6/18, przypadek blokady stadionu skutkujący wyborem innego slotu, współdzielony stadion, celowo sprzeczna dostępność, mapowanie UNKNOWN i MODEL_INVALID bez polegania na flaky timeout. Test, w którym początkowy rozkład kolejek/hint nie działa, a model może znaleźć inny rozkład. Testy CP-SAT nie mają wymagać jednego konkretnego rozwiązania, jeśli istnieje kilka poprawnych. Użyj niezależnego validatora z kolejnego promptu do finalnego potwierdzenia wyników.

Nie deklaruj benchmarku 918 spotkań; w tym branchu mierzymy faktyczny czas małego przypadku i testujemy kombinatorykę generatora dla 18 drużyn. Zakończ działającym kodem, testami i raportem.
```

## 6. Prompt 04 — Independent validation & planning application

```text
Zaimplementuj niezależny ScheduleValidator, niezależny od OR-Tools, który na podstawie PlanningProblem i wynikowych MatchAssignment odtwarza oczekiwane pary oraz sprawdza reguły bez używania CandidateGenerator, ConstraintCompiler ani sprawdzania wyłącznie listy zmiennych solvera. Może współdzielić jawne value objects i semantykę przedziału, nie implementację formuł solvera. Weryfikuj kompletność par kierunkowych, brak duplikatów ID/par, edycję i uczestnictwo, gospodarza/gościa, dokładnie jeden mecz drużyny/kolejkę, liczbę kolejek, podział połówek, legalny slot/okno i stadion, kolizje czasowe drużyn i obiektu, niedostępność stadionu. Sprawdź również wartości brakujące/nieznane. Raport ma zawierać stabilne kody reguł, identyfikatory spotkań/zasobów, konkretne komunikaty, liczbę naruszeń. Rzeczywista liczba spotkań i dom/wyjazd jako proste metryki. Zero naruszeń dotyczy tylko reguł FS-001, nie pełnego regulaminu PZPN.

Zaimplementuj GenerateSchedule use case: odczyt spójnego snapshotu danych -> solver poza transakcją SQL -> walidator -> zapis tylko kompletnego i poprawnego wyniku. Nie przetrzymuj transakcji/połączenia DB podczas solvera. Każdy udany run tworzy osobny zapisany Schedule z przydziałami do stabilnych Fixture ID. To prosta historia wyników potrzebna do dalszego planowania, nie system audytu. Aktualny/ostatni poprawny terminarz jest wyznaczany jednoznacznie; awaria lub niewykonalność nie nadpisuje go. Transakcyjny zapis nagłówka i wszystkich 12 przydziałów, rollback przy awarii. FK i unique(schedule_id,fixture_id), unikalność pary kierunkowej w edycji. Nie duplikuj fixture przy powtórnym generowaniu. Testy na PostgreSQL i test rollbacku.

Użyj małego synchronicznego wywołania HTTP z ograniczonym czasem dla 4-drużynowego demo (nie wprowadzaj jeszcze trwałej kolejki zadań, SSE i rozbudowanych workerów). Przygotuj wyraźny port use case, żeby w FS-003 można było dodać async job bez zmiany silnika. Globalny limit 1 aktywnego obliczenia w pojedynczej instancji MVP, odrzucenie równoległego wywołania w kontrolowany sposób (409 lub 429, udokumentuj); zwolnij blokadę w finally. Limit max rozmiaru wejścia dla endpointu demo. Nie trzymaj operacji niezależnej od requestu w tle bez kontraktu. Dane demo są stałe w FS-001, z wyjątkiem jawnego scenariusza blokady przekazywanego w żądaniu; nie twórz jeszcze CRUD administracyjnego.

Zaimplementuj testy validatora na celowo zepsutych terminarzach (brak meczu, duplikat, zły stadion, zła kolejka, overlap, blokada przecinająca mecz). Test use case odrzucający niepoprawny wynik fake solvera niezależnie od statusu FEASIBLE. Testy realnego solvera + walidatora dla demo, blokady i sprzecznych danych. Nie akceptuj częściowego rozwiązania jako poprawnego sezonu. Raportuj tylko wykonane testy.
```

## 7. Prompt 05 — Competition workspace REST API

```text
Udostępnij minimalne działające API FrameSync. Kontrolery w bootstrap, DTO/request/response niezależne od domeny i JDBC. Używaj wersjonowania /api/v1 i dokumentacji OpenAPI (kompatybilna biblioteka lub jawny sprawdzany kontrakt w repo; nie dodawaj niedziałającej integracji). JSON, ISO 8601, stabilne identyfikatory. Jakarta Validation, jednolite błędy Problem Details bez stack trace, SQL lub szczegółów sekretów. Brak kont użytkowników i SSO w lokalnym MVP, serwis nie jest gotowy do publicznego wdrożenia. Preferuj same-origin i nie włączaj wildcard CORS.

Minimalne endpointy:
GET /api/v1/competitions — trzy docelowe ligi i osobne demo, status dostępności danych.
GET /api/v1/competition-seasons — dostępny sezon demo i metadane; filtrowanie opcjonalne.
GET /api/v1/competition-seasons/{id}/planning-input — zespoły, stadiony, kolejki, dopuszczalne sloty i oznaczenie danych demo.
POST /api/v1/schedules/generate — competitionSeasonId i opcjonalnie venueUnavailability (venueId,start,end; maksymalnie mała udokumentowana liczba blokad); dozwolone wyłącznie demo w tym branchu. Zwróć wynik obliczeń i raport; w przypadku sukcesu 201 z Location na schedule; brak rozwiązania zwraca jawny rezultat biznesowy z kodem/statusami solvera, bez fake scheduleId (np. 200 dla rozstrzygniętego wyniku obliczeń; opisz w OpenAPI). Błędne dane 400/422, nieznane ID 404, busy 409, błąd wewnętrzny 500. UNKNOWN to osobny wynik, nie INFEASIBLE. MODEL_INVALID to błąd silnika, nie błąd użytkownika.
GET /api/v1/competition-seasons/{id}/schedules — lista zapisanych wyników uporządkowana deterministycznie, może być pusta.
GET /api/v1/schedules/{id} — dane wszystkich przydziałów, nazwy klubów/drużyn, round, venue, kickoff, raport i metryki wynikające z obliczeń.

Nie implementuj endpointów bez pokrycia funkcjonalnością. Dokumentuj przykładowe request/response także dla braku rozwiązania. Zadbaj o maksymalny rozmiar danych i dozwolone przedziały czasowe. Nie pozwól wysłać arbitralnej konfiguracji natywnego solvera przez API. Testy HTTP na Spring Boot + PostgreSQL z rzeczywistym solverem dla głównego przepływu. Sprawdź statusy błędów, Location, typy DTO i persist po kolejnym GET. W raporcie pokaż przykładowy payload i wyniki testów.
```

## 8. Prompt 06 — Premium FrameSync frontend

```text
Zbuduj profesjonalny, działający frontend React + TypeScript strict + Vite + pnpm. React Router, TanStack Query, Tailwind CSS, potrzebne komponenty shadcn/ui, Lucide. Nie instaluj bibliotek map/wykresów i ciężkiego kalendarza, jeśli nie są potrzebne. Nie buduj marketingowej landing page. Interfejs to aplikacja operacyjna dla organizatora rozgrywek. Polski jako podstawowy język UI, nazwy kodu po angielsku. Jednolity słownik komunikatów i design tokens; nie dodawaj pełnego i18n frameworka, jeśli zbędny.

Kierunek designu: premium, jasne neutralne powierzchnie, grafitowa nawigacja, głęboka sportowa zieleń jako akcent (np. #168457), czytelna typografia, precyzyjne odstępy, brak przesadzonych gradientów i ogromnych kart. FrameSync wordmark i prosty oryginalny znak SVG, nie logo PZPN. Jasny i ciemny motyw z kontrastem, preferencją systemową oraz zapamiętywaniem wyboru. Desktop-first, tablet i telefon bez poziomego overflow całej strony. Przycisk z loading/disabled, focus-visible, label formularzy, klawiatura i tekstowe statusy. Nie używaj zdalnych fontów, CDN, zdjęć ani innych zależności internetowych w czasie demo.

Struktura: src/app (providers, layout, routes), src/features/{overview,competitions,scheduling}, src/shared/{api,ui,types,utils}, styles. Feature modules; bez wielkiego App.tsx, logiki domenowej w komponentach i powielania server state. Typowany klient API zgodny z OpenAPI, obsługa Problem Details. TanStack Query do zapytań/mutacji; no retry dla generate POST; invalidate po sukcesie. Czas kickoff wyświetlaj jawnie w Europe/Warsaw. Nie przeliczaj poprawności terminarza w UI jako źródła prawdy.

Działające widoki:
- Przegląd: rzeczywisty stan katalogu, dostępne dane, ostatni poprawny wynik (lub empty state), przycisk przejścia do planowania. Nie pokazuj 918 jako liczby istniejących meczów; docelowy zakres może być oznaczony tekstem.
- Rozgrywki: trzy rzeczywiste nazwy lig z informacją „Dane sezonu jeszcze niedostępne” oraz odrębna karta Demo, aktywny sezon, lista 4 drużyn i stadionów.
- Planowanie: wybór sezonu demo, krótki opis wdrożonych reguł, opcjonalne dodanie blokady stadionu z wyborem spośród jawnych przedziałów/slotów i poprawną konwersją czasu. Generate Schedule / Generuj terminarz uruchamia faktyczny POST. Loading uczciwy (bez losowego %); komunikaty dla FEASIBLE/OPTIMAL/INFEASIBLE/UNKNOWN i błędów; zachowaj ostatni poprawny wynik, jeśli kolejna próba nie powiedzie się. Bez udawania pełnej zgodności z PZPN.
- Terminarz: 6 kolejek, lista/tabela 12 spotkań i filtr drużyny, stadium, godziny, raport poprawności oraz czas solvera. Czytelny mobilny widok listy. Po odświeżeniu aplikacja odczytuje wyniki z GET, a nie localStorage. Empty/error/loading states i możliwość ponownego odczytu. Nie pokazuj pustych ekranów przyszłych modułów; można dodać nieinteraktywny tekst o dalszym kierunku.

Każdy przycisk w MVP wykonuje rzeczywistą funkcję. Żadnych mock API, hardcodowanych KPI, fake match data ani symulowanych statusów w kodzie produkcyjnym. Testowe mocki wyłącznie w testach UI. Zaimplementuj Vitest/Testing Library dla formatowania, formularza, stanów błędów i disabled. Uruchom lint, typecheck, testy i build. Jeżeli masz możliwość podglądu przeglądarki, zweryfikuj układ na 1440, 1024 i 390 px w light/dark; nie deklaruj wizualnej weryfikacji bez wykonania. Zwróć raport i listę faktycznie działających funkcji.
```

## 9. Prompt 07 — One-command runtime & real E2E

```text
Dokończ uruchamialność całego FS-001. Compose: frontend (Nginx, statyczny build SPA i reverse proxy /api do backendu), backend (JVM, native OR-Tools), PostgreSQL 19 (persistent volume). Jawne wersje obrazów, Dockerfile multi-stage, frozen pnpm lockfile, spójne healthchecks, depends_on service_healthy tam, gdzie potrzebne. Nginx SPA fallback nie może przechwytywać błędów /api. Proxy timeout dłuższy od dozwolonego czasu demo solve z marginesem, nie nieograniczony. Porty lokalne 127.0.0.1. Dane dostępowe z .env; .env.example zawiera bezpieczne instrukcje i jawnie lokalne wartości przykładowe, bez prawdziwych sekretów. Nie commituj .env. Jednorazowe kopiowanie pliku env przed komendą jest dopuszczalne; następnie docker compose up -d --build. Żaden komponent nie zależy od zewnętrznych usług po pobraniu/zbudowaniu obrazów.

Dodaj powtarzalny smoke script dla PowerShell i CI/Linux (lub jeden przenośny skrypt Node z udokumentowanym uruchomieniem). Czekanie na health z limitem, GET katalogu i sezonu, POST generate, niezależna kontrola 12 spotkań i 6 kolejek, GET zapisanego wyniku. Test powtórnego generowania (fixture IDs stałe, oddzielny schedule), scenariusz blokady wybranego terminu stadionu i sprzeczny scenariusz nie tworzący nowego schedule. Sprawdź po restarcie aplikacji, że poprawny wynik nadal jest dostępny; nie usuwaj istniejących wolumenów użytkownika. Testy izoluj przez oddzielną nazwę projektu Compose i własne wolumeny. Usuwaj tylko zasoby testowego projektu, bez globalnego docker prune.

Dodaj Playwright z rzeczywistym UI i API/solver/DB, bez mocków w E2E: wejście do demo, kliknięcie generowania, sprawdzenie 12 spotkań, 6 kolejek, poprawnego raportu, reload i ponowny odczyt; drugi scenariusz blokady stadionu, brak kolizji z blokadą. Testy stabilne: role/label zamiast klas CSS, warunkowe oczekiwania bez magicznych sleep. Minimum desktop Chromium + jeden mobilny viewport dla podstawowego layoutu; screenshot przy awarii. Uruchom native smoke w finalnym obrazie backendu. Zbierz logi, exit codes, test reports. Nie przedstawiaj curl ani mock testów jako pełnego E2E.

Dopisz do README instrukcję Windows/PowerShell i Linux: wymagania, konfiguracja .env, start, URL, demo krok po kroku, testy, stop bez kasowania danych i świadome resetowanie wyłącznie lokalnych danych (osobno ostrzeżenie). Bez fikcyjnych odznak CI.
```

## 10. Prompt 08 — CI, quality gates & dependency hygiene

```text
Przygotuj GitHub Actions dla FS-001. Nie rozbudowuj enterprise security platform. Realne wymagane joby: backend build/format/test (JUnit i Testcontainers), frontend frozen install/lint/typecheck/test/build, Compose build + native runtime smoke + pełny Playwright E2E na Linux. Użyj kompatybilnych przypiętych wersji akcji (preferuj pełne SHA z komentarzem wersji), minimalne permissions, cache bez sekretów, concurrency dla tego samego PR. Ustal jeden spójny mechanizm uruchamiania testów lokalnie i w CI. Nie dodawaj dziesiątek workflow. Testy integracyjne muszą faktycznie działać i nie mogą się cicho skipować w CI. Zapisuj raporty i logi awarii z sensownym retention, nie uploaduj .env.

Sprawdź zależności i obrazy narzędziem dostępnego ekosystemu (np. pnpm audit oraz skan SCA/obrazu, jeśli realnie dostępny). Zaktualizuj podatne zależności, jeśli istnieją kompatybilne poprawki; nie ignoruj krytycznych/wysokich podatności. Nie deklaruj zera CVE bez wyniku skanera; zgłoś brak narzędzia, brak poprawki lub awarię rejestru. Nie zmieniaj uzgodnionych ustawień architektury ani nie osłabiaj gate w celu uzyskania zielonego CI. Dla przejściowej awarii zależności ograniczony retry na poziomie pobierania (nie powtarzanie błędnych testów do skutku). Nie dodawaj niepotrzebnych frameworków i generatorów.

Sprawdź granice modułów na poziomie Gradle i testu architektonicznego (ArchUnit jeśli uzasadniony). Domain bez Spring/JDBC/OR-Tools; engine bez web/persistence. TypeScript strict bez any używanego jako obejście, brak hardcoded secrets, brak mocków w runtime. Sprawdź zależności tranzytywne JNI i rzeczywistą konfigurację Linux runtime. Wszystkie testy uruchom, które środowisko pozwala; raportuj PASS/FAIL/BLOCKED/NOT RUN osobno. Jeśli nie masz dostępu do GitHub Actions, oznacz zdalny CI jako niewykonany; nie wymyślaj linku do runa.
```

## 11. Prompt 09 — Final no-mercy review & delivery

```text
Przeprowadź rygorystyczne końcowe review FS-001 i napraw wszystkie znalezione problemy w zakresie brancha. Zacznij od git status, diff względem właściwej bazy, sprawdzenia plików i testów. Nie zmieniaj projektu na kolejne branche. Nie wykonuj merge ani push. Zweryfikuj rzeczywiste zachowanie, nie tylko obecność klas i README.

P0: build, Docker, realny OR-Tools w finalnym obrazie, poprawność domeny, complete schedule, niezależny walidator, transakcyjny zapis, realny UI, brak utraty wyniku przy niepowodzeniu. P1: kolizje i granice przedziałów, błędy HTTP, współbieżność, ponowne generowanie, scope edycji, strefy czasowe, powtarzalność seed i dostępność UI. P2: jakość kodu, zbędne zależności, czytelność, layout, dokumentacja. Napraw root cause, nie osłabiaj testów ani nie usuwaj funkcji. Ograniczenia z przyszłych branchy nie są findingami FS-001, o ile nie ma deklaracji, że są już wdrożone.

Wykonaj kryteria akceptacji z sekcji 12. Podsumuj: zakres, wykonane zmiany, dokładne wersje, komendy i ich exit codes, wyniki rzeczywistego solve (czas, status, liczba meczów, liczba naruszeń), testy, ewentualne nierozwiązane problemy i ograniczenia, instrukcja uruchomienia. Zaktualizuj README i krótki docs/branch-scope.md, bez marketingowych claimów i bez fikcyjnych metryk. Przygotuj krótki angielski opis PR (Summary, Key capabilities, Validation, Scope notes). Zakończ rekomendacją READY FOR REVIEW lub NOT READY (z powodami); nie deklaruj READY, jeśli wymagany E2E lub native smoke nie został wykonany. Nie merguj.
```

## 12. Definition of Done — FS-001

| ID | Wymagany dowód |
|---|---|
| D01 | Repo ma czytelne granice modułów; kompiluje się na Java 25. |
| D02 | Po jednorazowym przygotowaniu `.env`, `docker compose up -d --build` uruchamia backend, frontend i PostgreSQL. |
| D03 | CP-SAT działa na finalnym obrazie runtime, także dla małego modelu sprzecznego. |
| D04 | Katalog trzech lig jest odrębny od fikcyjnej ligi demonstracyjnej. |
| D05 | UI generuje przez prawdziwe API komplet 12 meczów i 6 kolejek dla 4 drużyn. |
| D06 | Każdy zespół: 3 mecze domowe, 3 wyjazdowe; dokładnie jeden mecz w każdej kolejce. |
| D07 | Niezależny walidator: zero naruszeń zaimplementowanych reguł FS-001; odrzuca zmutowane błędne terminarze. |
| D08 | Blokada stadionu jest respektowana w rzeczywistym solve, łącznie z przedziałem zajętości. |
| D09 | Sprzeczny przypadek nie tworzy poprawnego schedule i nie nadpisuje wcześniejszego wyniku; UNKNOWN nie jest INFEASIBLE. |
| D10 | Po ponownym generowaniu fixture ID pozostają stałe; po restarcie dane pozostają w PostgreSQL. |
| D11 | UI obsługuje realne stany loading, empty, error, success i jest czytelny w light/dark oraz na małym ekranie. |
| D12 | Testy jednostkowe, PostgreSQL integration, native runtime smoke i pełny E2E wykonane, wynik udokumentowany. |
| D13 | CI nie pomija testów; rzeczywisty stan zdalnych checków jest jawny. |
| D14 | README zawiera powtarzalną instrukcję uruchomienia, testów i demonstracji. |
| D15 | Brak fikcyjnej integracji PZPN, niezmierzonych KPI, pustych funkcji i niejawnych danych demo. |

### Test demonstracyjny ręczny

```powershell
Copy-Item .env.example .env  # tylko jeżeli .env jeszcze nie istnieje; uzupełnij lokalne wartości
# po jednorazowym setupie:
docker compose up -d --build
docker compose ps
```

Otwórz `http://localhost:8080`, wybierz Demo, wygeneruj, sprawdź 12 meczów i raport, odśwież stronę, wybierz blokadę stadionu, wygeneruj ponownie i sprawdź jej respektowanie. Wykonaj również scenariusz niewykonalny poprzez API/test, zależnie od możliwości formularza. Zatrzymanie: `docker compose down` (bez `-v`). Nie deklaruj wyniku tego testu przed faktycznym wykonaniem.

## 13. Granice i kierunek dalszego rozwoju

| Branch | Business capability |
|---|---|
| FS-001 | Competition Planning Workspace |
| FS-002 | Football Competition Management |
| FS-003 | Season Schedule Generation |
| FS-004 | Competition Rules & Constraints |
| FS-005 | Logistics & Media Optimization |
| FS-006 | Dynamic Schedule Adaptation |
| FS-007 | Planning Insights & Decision Support |
| FS-008 | Football Ecosystem Integration |

FS-001 nie obejmuje danych 54 rzeczywistych drużyn, pełnej optymalizacji 918 spotkań, wieloligowej alokacji, całego katalogu regulaminów, logistyki podróży, PZPN+ ani produkcyjnego API Extranet. Sloty i blokada stadionu są pierwszym realnym rozszerzeniem algorytmu. Kolejny branch zaczyna się od rzeczywistych danych trzech lig, następnie pełny solve z limitami i async jobs. W kolejnych etapach priorytetem są obowiązkowe reguły, potrzeby klubów, odpoczynek, współdzielone zasoby, media/PZPN+, porównanie i naprawa terminarza. Porty i identyfikatory projektujemy teraz, nie budujemy niepotwierdzonych adapterów. Przyszła integracja wymaga dokumentacji, dostępu i potwierdzonych parametrów organizatora. Produkcyjne wdrożenie wymaga dodatkowego bezpieczeństwa.

## 14. Materiały referencyjne

- PZPN Innovation Hub Hackathon: https://www.pzpn.pl/public/innovation_hub_hackathon_2026.pdf — materiał wskazany przez użytkownika; wymagania biznesowe i kryteria wydarzenia. Parametry reguł demo nie są przepisami federacji.
- Regulaminy i materiały federacji: https://www.pzpn.pl/ — w kolejnych branchach zweryfikować obowiązujące wersje osobno dla każdej ligi.
- OR-Tools Java: https://developers.google.com/optimization/install/java
- CP-SAT: https://developers.google.com/optimization/cp/cp_solver
- Spring Boot system requirements: https://docs.spring.io/spring-boot/system-requirements.html
- PostgreSQL 19: https://www.postgresql.org/docs/19/
- Gradle compatibility: https://docs.gradle.org/current/userguide/compatibility.html

**Najważniejsze: FS-001 kończy się rzeczywistym, małym produktem, nie tylko scaffoldingiem.**
