# FrameSync

**TeamMi · Hackathon PZPN 2026**

FrameSync to narzędzie do układania i naprawy terminarzy piłkarskich. Silnik Java wykorzystuje Google OR-Tools CP-SAT do uwzględniania ograniczeń rozgrywek, wyborów telewizyjnych i bezpieczeństwa oraz minimalizacji przerw dom–wyjazd. Program przyjmuje plik JSON i zapisuje wynik w formacie konkursowym. Operator terminala pozwala przeliczać terminarz po zmianie wyboru TV, wyświetlać macierz dom/wyjazd, analizować sprzeczności i eksportować mecze do CSV.

Nie potrzeba serwera HTTP, bazy danych ani instalacji Javy i OR-Tools na hoście. Solver działa w kontenerze Linux bez dostępu do sieci.

## 1. Wymagania

- Git i działający Docker z kontenerami Linux (na Windowsie np. Docker Desktop).
- Python 3.10+ tylko do operatora i testów.
- Oficjalny pakiet PZPN z katalogami `tests` i `validator` jest potrzebny do niezależnej walidacji i testów publicznych, nie do obliczenia własnego pliku wejściowego.

W poniższych instrukcjach pakiet organizatora jest rozpakowany do katalogu `pzpn2026` **obok** repozytorium. Przykładowy plik wejściowy pochodzi z tego pakietu, a nie z repozytorium. Jeśli masz pakiet w innym miejscu, zmień zmienną `PACKAGE`. Na Windowsie wykonuj sekcje PowerShell, na Linuxie lub macOS — Bash. Wszystkie polecenia po sklonowaniu wykonuj w katalogu repozytorium.

## 2. Pobranie i budowa obrazu

Budowę wykonaj raz. Kolejne obliczenia korzystają z tego samego obrazu. Pierwsza budowa może wymagać internetu do pobrania obrazów bazowych i zależności Gradle.

### PowerShell

```powershell
git clone https://github.com/MiloszPodsiadly/framesync-pzpn-hackathon.git
cd framesync-pzpn-hackathon
docker info
docker build -t framesync:final .
if ($LASTEXITCODE -ne 0) { throw 'Budowa obrazu nie powiodła się' }
docker image inspect framesync:final --format '{{.Id}}'
```

### Bash

```bash
git clone https://github.com/MiloszPodsiadly/framesync-pzpn-hackathon.git
cd framesync-pzpn-hackathon
docker info
docker build -t framesync:final . && \
  docker image inspect framesync:final --format '{{.Id}}'
```

Jeżeli repozytorium jest już pobrane, pomiń klonowanie i przejdź do jego katalogu. Po nieudanej budowie nie uruchamiaj starszego obrazu pod tym samym tagiem. Główny `Dockerfile` sam kompiluje kod i przygotowuje natywne biblioteki OR-Tools.

## 3. Uruchomienie solvera

Poniżej rozwiązujemy `base_01` z pakietu organizatora. Wejście montujemy tylko do odczytu, wynik zapisujemy na hoście w osobnym katalogu. Własne dane można uruchomić identycznie, zmieniając ścieżkę wejścia na inny plik w oficjalnym formacie JSON.

### PowerShell

```powershell
$PACKAGE = (Resolve-Path ../pzpn2026).Path
$INPUT_FILE = (Resolve-Path "$PACKAGE/tests/base/base_01.input.json").Path
$WORK = (New-Item -ItemType Directory -Force -Path ../framesync-work).FullName
$RUN = (New-Item -ItemType Directory -Path (Join-Path $WORK ([guid]::NewGuid().ToString()))).FullName
$RESULT_DIR = (New-Item -ItemType Directory -Path (Join-Path $RUN 'result')).FullName

docker run --rm --pull=never --network none --read-only `
  --user 10000:10000 --cpus=2 --memory=1g --memory-swap=1g --pids-limit=128 `
  --tmpfs /tmp:rw,noexec,nosuid,nodev,size=64m,mode=1777 `
  --mount "type=bind,source=$INPUT_FILE,target=/task/input.json,readonly" `
  --mount "type=bind,source=$RESULT_DIR,target=/result" `
  framesync:final --input /task/input.json --output /result/result.json
if ($LASTEXITCODE -ne 0) { throw 'Solver zakończył pracę błędem' }
$RESULT = Join-Path $RESULT_DIR 'result.json'
Write-Host "Wynik: $RESULT"
Get-Content $RESULT -Raw
```

### Bash

```bash
PACKAGE="$(cd ../pzpn2026 && pwd -P)"
INPUT_FILE="$PACKAGE/tests/base/base_01.input.json"
mkdir -p ../framesync-work
WORK="$(cd ../framesync-work && pwd -P)"
RUN="$(mktemp -d "$WORK/run.XXXXXX")"
RESULT_DIR="$RUN/result"
mkdir "$RESULT_DIR"
# Dedykowany pusty katalog musi być zapisywalny przez UID 10000.
chmod a+rwx "$RESULT_DIR"

docker run --rm --pull=never --network none --read-only \
  --user 10000:10000 --cpus=2 --memory=1g --memory-swap=1g --pids-limit=128 \
  --tmpfs /tmp:rw,noexec,nosuid,nodev,size=64m,mode=1777 \
  --mount "type=bind,source=$INPUT_FILE,target=/task/input.json,readonly" \
  --mount "type=bind,source=$RESULT_DIR,target=/result" \
  framesync:final --input /task/input.json --output /result/result.json && \
  cat "$RESULT_DIR/result.json"
RESULT="$RESULT_DIR/result.json"
printf 'Wynik: %s\n' "$RESULT"
```

Wynik znajdziesz w `result.json` w katalogu wypisanym przez polecenia. Na Linuxie plik wejściowy musi być czytelny dla UID 10000. Montowanie katalogu hosta zachowuje wynik po zakończeniu kontenera; limit 4 MiB dla katalogu wynikowego jest dodatkowo sprawdzany przez harness testowy.

## 4. Operator — terminarz, wybór TV i CSV

Operator jest skryptem Python, który używa już zbudowanego obrazu. Nie uruchamia serwera. Kontynuuj w tym samym terminalu, aby zachować zmienne z poprzedniego kroku.

### PowerShell

```powershell
python -X utf8 scripts/competition/operate.py show $INPUT_FILE $RESULT
$DEMO = Join-Path $RUN 'tv'
python -X utf8 scripts/competition/operate.py tv $INPUT_FILE --id TV1 --round 2 --first Legia --second Wisla --home Legia --out $DEMO --image framesync:final
python -X utf8 scripts/competition/operate.py show "$DEMO/input.json" "$DEMO/result/result.json"
python -X utf8 scripts/competition/operate.py csv "$DEMO/result/result.json" "$DEMO/fixtures.csv"
Get-Content "$DEMO/fixtures.csv" -TotalCount 6
```

### Bash

```bash
python3 -X utf8 scripts/competition/operate.py show "$INPUT_FILE" "$RESULT"
DEMO="$RUN/tv"
python3 -X utf8 scripts/competition/operate.py tv "$INPUT_FILE" --id TV1 --round 2 --first Legia --second Wisla --home Legia --out "$DEMO" --image framesync:final
python3 -X utf8 scripts/competition/operate.py show "$DEMO/input.json" "$DEMO/result/result.json"
python3 -X utf8 scripts/competition/operate.py csv "$DEMO/result/result.json" "$DEMO/fixtures.csv"
head -n 6 "$DEMO/fixtures.csv"
```

`tv` zastępuje wybór o tym samym identyfikatorze lub dodaje nowy. `--home` wskazuje gospodarza. Przeliczenie nie zmienia oryginalnego wejścia. `--out` oraz ścieżka eksportu muszą wskazywać nowe, nieistniejące miejsce. Użyj nazw drużyn występujących w swoim pliku.

### Raport sprzeczności

PowerShell:

```powershell
python -X utf8 scripts/competition/operate.py solve "$PACKAGE/tests/K19/K19_01.input.json" --out "$RUN/conflict" --image framesync:final
python -X utf8 scripts/competition/operate.py show "$RUN/conflict/input.json" "$RUN/conflict/result/result.json"
```

Bash:

```bash
python3 -X utf8 scripts/competition/operate.py solve "$PACKAGE/tests/K19/K19_01.input.json" --out "$RUN/conflict" --image framesync:final
python3 -X utf8 scripts/competition/operate.py show "$RUN/conflict/input.json" "$RUN/conflict/result/result.json"
```

## 5. Testowanie

Testy są opcjonalne i nie są częścią normalnego uruchomienia aplikacji. Polecenia nie wysyłają zgłoszeń do API i nie wymagają klucza. Używają obrazu `framesync:final`, zbudowanego w kroku 2. Własne testy Javy uruchamiają się w osobnym środowisku Gradle Linux, aby uniknąć problemów natywnego OR-Tools na Windowsie.

### PowerShell

```powershell
# Pięć zadań kwalifikacyjnych
python -X utf8 scripts/run-pzpn-public-tests.py --package-root $PACKAGE --image framesync:final --suite base --bounded-tmp --bounded-result

# Jeden przypadek optymalizacyjny
python -X utf8 scripts/run-pzpn-public-tests.py --package-root $PACKAGE --image framesync:final --suite K3 --test K3_01 --bounded-tmp --bounded-result --workers 2 --seed 2027

# Pełny zestaw publiczny, bez eksportowania raportów
python -X utf8 scripts/run-pzpn-public-tests.py --package-root $PACKAGE --image framesync:final --suite all --bounded-tmp --bounded-result --measure-peak --workers 2 --seed 2027 --require-full-score

# Własne testy Javy i Pythona
$REPO = (Get-Location).Path
docker run --rm --mount "type=bind,source=$REPO,target=/workspace" -w /workspace gradle:9.9.3-jdk25-noble gradle --no-daemon spotlessCheck verifyArchitectureBoundaries test
python -X utf8 -m unittest discover -s scripts/competition -p 'test_*.py'
```

### Bash

```bash
# Pięć zadań kwalifikacyjnych
python3 -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite base --bounded-tmp --bounded-result

# Jeden przypadek optymalizacyjny
python3 -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite K3 --test K3_01 --bounded-tmp --bounded-result --workers 2 --seed 2027

# Pełny zestaw publiczny, bez eksportowania raportów
python3 -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite all --bounded-tmp --bounded-result --measure-peak --workers 2 --seed 2027 --require-full-score

# Własne testy Javy i Pythona
docker run --rm --mount "type=bind,source=$PWD,target=/workspace" -w /workspace gradle:9.9.3-jdk25-noble gradle --no-daemon spotlessCheck verifyArchitectureBoundaries test
python3 -X utf8 -m unittest discover -s scripts/competition -p 'test_*.py'
```

Harness uruchamia niezależny walidator organizatora. `--require-full-score` wymaga pełnych 195 punktów publicznych, a nie tylko 45 poprawnych odpowiedzi. Wynik optymalizacji w ograniczonym czasie może się różnić między uruchomieniami. Szczegóły testów reguł, integracji, sprzeczności, własności i czasu znajdują się w [dokumentacji weryfikacji](docs/verification.md).

## 6. Interpretacja wyniku

| Status | Znaczenie |
|---|---|
| `FEASIBLE` | Znaleziono poprawny terminarz. Nie oznacza to automatycznie optimum ani pełnej punktacji. |
| `INFEASIBLE_PROVEN` | Solver udowodnił sprzeczność pełnego problemu. `conflict`, jeśli dostępne, zawiera identyfikatory reguł. |
| `UNKNOWN` | Nie udało się rozstrzygnąć problemu w dostępnym czasie lub dla obsługiwanego zakresu. |
| `INVALID_INPUT` | Dane wejściowe zostały odrzucone; szczegóły w `reason`, jeśli dostępne. |

## 7. Architektura

| Moduł | Odpowiedzialność |
|---|---|
| `backend/domain` | Model rozgrywek i ograniczeń. |
| `backend/application` | Przypadki użycia, niezależna walidacja i obliczanie jakości. |
| `backend/scheduling-engine` | Modele CP-SAT i strategie wyszukiwania. |
| `backend/offline-runner` | Odczyt i zapis JSON, uruchomienie solvera. |
| `scripts/` | Operator, klient konkursowy i narzędzia testowe. |

FrameSync wykorzystuje Java 25, Gradle 9.9.3, OR-Tools CP-SAT, Jackson, Python i Docker. Szczegóły: [architektura](docs/architecture.md).

Przykład rozszerzenia reguły: zakaz gry u siebie przechodzi od pola `home_forbidden` w `OfficialRequestParser` przez `OfficialOfflineRunner.toRoundOnlyProblem` do `RoundRestriction.HomeWindow`. `RoundModel` wymusza ograniczenie, a `RoundScheduleValidator` sprawdza je niezależnie. Nowa reguła powinna zachować identyfikator i mieć testy spełnienia, naruszenia i sprzeczności.

Zakres obejmuje przydział spotkań do kolejek i gospodarzy; nie obejmuje planowania godzin, stadionów ani sędziów.

## Licencja

MIT — [LICENSE](LICENSE).
