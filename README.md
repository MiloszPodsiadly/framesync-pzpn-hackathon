# FrameSync

**TeamMi · Hackathon PZPN 2026**

FrameSync układa i naprawia terminarze piłkarskie z uwzględnieniem ograniczeń rozgrywek, wyborów telewizyjnych i bezpieczeństwa. Silnik Google OR-Tools CP-SAT optymalizuje terminarz. Operator terminalowy umożliwia przeliczanie spotkań, wyświetlanie macierzy dom–wyjazd, analizę sprzeczności i eksport CSV.

**Technologie:** Java 25, OR-Tools CP-SAT, Gradle, Jackson, Python, Docker.

## Wymagania

- Git i uruchomiony Docker z kontenerami Linux.
- Python 3.10+ do operatora i testów.
- Dostęp do internetu podczas pierwszej budowy obrazu.

Oba pakiety konkursowe znajdują się w repozytorium: `.datasets/pzpn2026_1` (etap 1) i `.datasets/pzpn2026_2/pzpn2026` (etap 2). Poniższe polecenia wykorzystują etap 2. Java i OR-Tools nie wymagają instalacji na hoście.

Polecenia wykonuj w głównym katalogu repozytorium. Obraz budujemy raz. Każda sekcja uruchomienia, operatora i testów ustawia własne zmienne, więc można rozpocząć ją w nowym terminalu. Polecenia w obrębie jednej sekcji wykonuj kolejno w tej samej sesji.

## PowerShell — Windows

### 1. Pobranie projektu i budowa obrazu

Jeśli repozytorium jest już sklonowane, pomiń pierwsze dwa polecenia.

```powershell
git clone https://github.com/MiloszPodsiadly/framesync-pzpn-hackathon.git
cd framesync-pzpn-hackathon
docker build -t framesync:final .
if ($LASTEXITCODE -ne 0) { throw 'Docker build failed' }
```

### 2. Uruchomienie solvera

Ustaw ścieżkę wejścia i utwórz nowy katalog wynikowy poza repozytorium.

```powershell
$PACKAGE = (Resolve-Path .datasets/pzpn2026_2/pzpn2026).Path
$INPUT_FILE = (Resolve-Path "$PACKAGE/tests/base/base_01.input.json").Path
$RUN = (New-Item -ItemType Directory -Path "../framesync-work/$([guid]::NewGuid())" -Force).FullName
$RESULT_DIR = (New-Item -ItemType Directory -Path "$RUN/result").FullName
$RESULT = "$RESULT_DIR/result.json"

docker run --rm --pull=never --network none --read-only `
  --user 10000:10000 --cpus=2 --memory=1g --memory-swap=1g --pids-limit=128 `
  --tmpfs /tmp:rw,noexec,nosuid,nodev,size=64m,mode=1777 `
  --mount "type=bind,source=$INPUT_FILE,target=/task/input.json,readonly" `
  --mount "type=bind,source=$RESULT_DIR,target=/result" `
  framesync:final --input /task/input.json --output /result/result.json
if ($LASTEXITCODE -ne 0) { throw 'Solver failed' }
Get-Content "$RESULT" -Raw
```

### 3. Operator terminalowy

Ta sekcja działa niezależnie od kroku 2. Operator korzysta z istniejącego obrazu, tworzy nowy wynik, wyświetla terminarz, zmienia wybór TV, eksportuje CSV i sprawdza przypadek sprzeczny.

```powershell
$PACKAGE = (Resolve-Path .datasets/pzpn2026_2/pzpn2026).Path
$INPUT_FILE = (Resolve-Path "$PACKAGE/tests/base/base_01.input.json").Path
$RUN = (New-Item -ItemType Directory -Path "../framesync-work/$([guid]::NewGuid())" -Force).FullName

python -X utf8 scripts/competition/operate.py solve "$INPUT_FILE" --out "$RUN/solve" --image framesync:final
if ($LASTEXITCODE -ne 0) { throw 'Operator solve failed' }
$RESULT = "$RUN/solve/result/result.json"
python -X utf8 scripts/competition/operate.py show "$INPUT_FILE" "$RESULT"

python -X utf8 scripts/competition/operate.py tv "$INPUT_FILE" --id TV1 --round 2 --first Legia --second Wisla --home Legia --out "$RUN/tv" --image framesync:final
if ($LASTEXITCODE -ne 0) { throw 'TV update failed' }
python -X utf8 scripts/competition/operate.py show "$RUN/tv/input.json" "$RUN/tv/result/result.json"
python -X utf8 scripts/competition/operate.py csv "$RUN/tv/result/result.json" "$RUN/tv/fixtures.csv"
Get-Content "$RUN/tv/fixtures.csv"

python -X utf8 scripts/competition/operate.py solve "$PACKAGE/tests/K19/K19_01.input.json" --out "$RUN/conflict" --image framesync:final
```

### 4. Testy (opcjonalnie)

Pięć testów bazowych, K3 oraz pełny zestaw 45 zadań:

```powershell
$PACKAGE = (Resolve-Path .datasets/pzpn2026_2/pzpn2026).Path
python -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite base --bounded-tmp --bounded-result
python -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite K3 --bounded-tmp --bounded-result
python -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite all --bounded-tmp --bounded-result --measure-peak --workers 2 --seed 2027 --require-full-score
```

Testy kodu Java w kontenerze Linux oraz testy Pythona:

```powershell
docker run --rm --mount "type=bind,source=$($PWD.Path),target=/workspace" -w /workspace gradle:9.9.3-jdk25-noble bash ./gradlew --no-daemon spotlessCheck verifyArchitectureBoundaries test
python -X utf8 -m unittest discover -s scripts/competition -p 'test_*.py'
```

## Bash — Linux / macOS

### 1. Pobranie projektu i budowa obrazu

Jeśli repozytorium jest już sklonowane, pomiń pierwsze dwa polecenia.

```bash
git clone https://github.com/MiloszPodsiadly/framesync-pzpn-hackathon.git
cd framesync-pzpn-hackathon
docker build -t framesync:final .
```

### 2. Uruchomienie solvera

```bash
PACKAGE="$(cd .datasets/pzpn2026_2/pzpn2026 && pwd -P)"
INPUT_FILE="$PACKAGE/tests/base/base_01.input.json"
mkdir -p ../framesync-work
WORK="$(cd ../framesync-work && pwd -P)"
RUN="$(mktemp -d "$WORK/run.XXXXXX")"
RESULT_DIR="$RUN/result"
mkdir "$RESULT_DIR"
chmod a+rwx "$RESULT_DIR"
RESULT="$RESULT_DIR/result.json"

docker run --rm --pull=never --network none --read-only \
  --user 10000:10000 --cpus=2 --memory=1g --memory-swap=1g --pids-limit=128 \
  --tmpfs /tmp:rw,noexec,nosuid,nodev,size=64m,mode=1777 \
  --mount "type=bind,source=$INPUT_FILE,target=/task/input.json,readonly" \
  --mount "type=bind,source=$RESULT_DIR,target=/result" \
  framesync:final --input /task/input.json --output /result/result.json &&
cat "$RESULT"
```

### 3. Operator terminalowy

Ta sekcja działa niezależnie od kroku 2 i wykorzystuje istniejący obraz.

```bash
PACKAGE="$(cd .datasets/pzpn2026_2/pzpn2026 && pwd -P)"
INPUT_FILE="$PACKAGE/tests/base/base_01.input.json"
mkdir -p ../framesync-work
WORK="$(cd ../framesync-work && pwd -P)"
RUN="$(mktemp -d "$WORK/run.XXXXXX")"

python3 -X utf8 scripts/competition/operate.py solve "$INPUT_FILE" --out "$RUN/solve" --image framesync:final &&
RESULT="$RUN/solve/result/result.json" &&
python3 -X utf8 scripts/competition/operate.py show "$INPUT_FILE" "$RESULT"

python3 -X utf8 scripts/competition/operate.py tv "$INPUT_FILE" --id TV1 --round 2 --first Legia --second Wisla --home Legia --out "$RUN/tv" --image framesync:final &&
python3 -X utf8 scripts/competition/operate.py show "$RUN/tv/input.json" "$RUN/tv/result/result.json" &&
python3 -X utf8 scripts/competition/operate.py csv "$RUN/tv/result/result.json" "$RUN/tv/fixtures.csv" &&
cat "$RUN/tv/fixtures.csv"

python3 -X utf8 scripts/competition/operate.py solve "$PACKAGE/tests/K19/K19_01.input.json" --out "$RUN/conflict" --image framesync:final
```

### 4. Testy (opcjonalnie)

Pięć testów bazowych, K3 oraz pełny zestaw 45 zadań:

```bash
PACKAGE="$(cd .datasets/pzpn2026_2/pzpn2026 && pwd -P)"
python3 -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite base --bounded-tmp --bounded-result
python3 -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite K3 --bounded-tmp --bounded-result
python3 -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite all --bounded-tmp --bounded-result --measure-peak --workers 2 --seed 2027 --require-full-score
```

Testy kodu Java w kontenerze Linux oraz testy Pythona:

```bash
docker run --rm --mount "type=bind,source=$PWD,target=/workspace" -w /workspace gradle:9.9.3-jdk25-noble bash ./gradlew --no-daemon spotlessCheck verifyArchitectureBoundaries test
python3 -X utf8 -m unittest discover -s scripts/competition -p 'test_*.py'
```

## Wyniki i testy

Wyniki solvera i operatora trafiają do `../framesync-work/`. Aby rozwiązać inne zadanie, ustaw `INPUT_FILE` na ścieżkę własnego pliku JSON. Na Linuxie wejście musi być czytelne, a katalog wyniku zapisywalny przez UID 10000. Operator wymaga nowego katalogu `--out`. Nazwy drużyn w wyborze TV muszą odpowiadać danym wejściowym.

| Status | Znaczenie |
|---|---|
| `FEASIBLE` | Poprawny terminarz. |
| `INFEASIBLE_PROVEN` | Udowodniona sprzeczność. Pole `conflict`, jeśli dostępne, wskazuje sprzeczne reguły. |
| `UNKNOWN` | Brak rozstrzygnięcia w dostępnym czasie. |
| `INVALID_INPUT` | Odrzucone dane wejściowe. |

Testy publiczne korzystają z niezależnego walidatora PZPN. Opcja `--require-full-score` sprawdza pełne 195 punktów; 45/45 poprawnych odpowiedzi nie gwarantuje maksymalnej oceny optymalizacji. Testy nie wysyłają zgłoszeń do API.

## Licencja

[MIT](LICENSE)
