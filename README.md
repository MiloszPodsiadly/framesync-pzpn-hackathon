# FrameSync

**TeamMi · Hackathon PZPN 2026**

FrameSync układa i naprawia terminarze piłkarskie z uwzględnieniem ograniczeń rozgrywek, wyborów telewizyjnych i bezpieczeństwa. Silnik Google OR-Tools CP-SAT optymalizuje terminarz, a operator terminalowy umożliwia przeliczanie spotkań, wyświetlanie macierzy dom–wyjazd, analizę sprzeczności i eksport CSV.

**Technologie:** Java 25, OR-Tools CP-SAT, Gradle, Jackson, Python, Docker.

## Wymagania

- Git i Docker z kontenerami Linux.
- Python 3.10+ do operatora i testów.
- Pakiety PZPN rozpakowane lokalnie w `.datasets/pzpn2026_1` (etap 1) i `.datasets/pzpn2026_2` (etap 2). Do poniższych poleceń używamy pakietu etapu 2. Dane nie są częścią repozytorium.

Java i OR-Tools nie wymagają instalacji na hoście. Wybierz instrukcję dla swojego terminala i wykonuj kolejne kroki w tej samej sesji. Obraz budujemy raz; pierwsza budowa wymaga dostępu do zależności.

## PowerShell — Windows

### 1. Pobranie projektu i budowa obrazu

```powershell
git clone https://github.com/MiloszPodsiadly/framesync-pzpn-hackathon.git
cd framesync-pzpn-hackathon
docker build -t framesync:final .
if ($LASTEXITCODE -ne 0) { throw 'Docker build failed' }
```

### 2. Uruchomienie solvera

```powershell
$PACKAGE = (Resolve-Path .datasets/pzpn2026_2).Path
if (-not (Test-Path "$PACKAGE/tests/index.json") -and (Test-Path "$PACKAGE/pzpn2026/tests/index.json")) {
    $PACKAGE = (Resolve-Path "$PACKAGE/pzpn2026").Path
}
if (-not (Test-Path "$PACKAGE/tests/index.json")) { throw 'Competition package not found' }
$INPUT_FILE = (Resolve-Path "$PACKAGE/tests/base/base_01.input.json").Path
$RUN = (New-Item -ItemType Directory -Path "../framesync-work/$([guid]::NewGuid())" -Force).FullName
$RESULT_DIR = (New-Item -ItemType Directory -Path "$RUN/result").FullName

docker run --rm --pull=never --network none --read-only `
  --user 10000:10000 --cpus=2 --memory=1g --memory-swap=1g --pids-limit=128 `
  --tmpfs /tmp:rw,noexec,nosuid,nodev,size=64m,mode=1777 `
  --mount "type=bind,source=$INPUT_FILE,target=/task/input.json,readonly" `
  --mount "type=bind,source=$RESULT_DIR,target=/result" `
  framesync:final --input /task/input.json --output /result/result.json
if ($LASTEXITCODE -ne 0) { throw 'Solver failed' }
$RESULT = "$RESULT_DIR/result.json"
Get-Content $RESULT -Raw
```

### 3. Operator terminalowy

```powershell
python -X utf8 scripts/competition/operate.py show $INPUT_FILE $RESULT
python -X utf8 scripts/competition/operate.py tv $INPUT_FILE --id TV1 --round 2 --first Legia --second Wisla --home Legia --out "$RUN/tv" --image framesync:final
python -X utf8 scripts/competition/operate.py show "$RUN/tv/input.json" "$RUN/tv/result/result.json"
python -X utf8 scripts/competition/operate.py csv "$RUN/tv/result/result.json" "$RUN/tv/fixtures.csv"
python -X utf8 scripts/competition/operate.py solve "$PACKAGE/tests/K19/K19_01.input.json" --out "$RUN/conflict" --image framesync:final
```

### 4. Testy (opcjonalnie)

```powershell
python -X utf8 scripts/run-pzpn-public-tests.py --package-root $PACKAGE --image framesync:final --suite base --bounded-tmp --bounded-result
python -X utf8 scripts/run-pzpn-public-tests.py --package-root $PACKAGE --image framesync:final --suite all --bounded-tmp --bounded-result --measure-peak --workers 2 --seed 2027 --require-full-score

docker run --rm --mount "type=bind,source=$($PWD.Path),target=/workspace" -w /workspace gradle:9.9.3-jdk25-noble bash ./gradlew --no-daemon spotlessCheck verifyArchitectureBoundaries test
python -X utf8 -m unittest discover -s scripts/competition -p 'test_*.py'
```

## Bash — Linux / macOS

### 1. Pobranie projektu i budowa obrazu

```bash
git clone https://github.com/MiloszPodsiadly/framesync-pzpn-hackathon.git
cd framesync-pzpn-hackathon
docker build -t framesync:final .
```

### 2. Uruchomienie solvera

```bash
PACKAGE="$(cd .datasets/pzpn2026_2 && pwd -P)"
if [ ! -f "$PACKAGE/tests/index.json" ] && [ -f "$PACKAGE/pzpn2026/tests/index.json" ]; then
  PACKAGE="$PACKAGE/pzpn2026"
fi
test -f "$PACKAGE/tests/index.json" || { echo 'Competition package not found' >&2; exit 1; }
INPUT_FILE="$PACKAGE/tests/base/base_01.input.json"
mkdir -p ../framesync-work
WORK="$(cd ../framesync-work && pwd -P)"
RUN="$(mktemp -d "$WORK/run.XXXXXX")"
RESULT_DIR="$RUN/result"
mkdir "$RESULT_DIR"
chmod a+rwx "$RESULT_DIR"

docker run --rm --pull=never --network none --read-only \
  --user 10000:10000 --cpus=2 --memory=1g --memory-swap=1g --pids-limit=128 \
  --tmpfs /tmp:rw,noexec,nosuid,nodev,size=64m,mode=1777 \
  --mount "type=bind,source=$INPUT_FILE,target=/task/input.json,readonly" \
  --mount "type=bind,source=$RESULT_DIR,target=/result" \
  framesync:final --input /task/input.json --output /result/result.json
RESULT="$RESULT_DIR/result.json"
cat "$RESULT"
```

### 3. Operator terminalowy

```bash
python3 -X utf8 scripts/competition/operate.py show "$INPUT_FILE" "$RESULT"
python3 -X utf8 scripts/competition/operate.py tv "$INPUT_FILE" --id TV1 --round 2 --first Legia --second Wisla --home Legia --out "$RUN/tv" --image framesync:final
python3 -X utf8 scripts/competition/operate.py show "$RUN/tv/input.json" "$RUN/tv/result/result.json"
python3 -X utf8 scripts/competition/operate.py csv "$RUN/tv/result/result.json" "$RUN/tv/fixtures.csv"
python3 -X utf8 scripts/competition/operate.py solve "$PACKAGE/tests/K19/K19_01.input.json" --out "$RUN/conflict" --image framesync:final
```

### 4. Testy (opcjonalnie)

```bash
python3 -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite base --bounded-tmp --bounded-result
python3 -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite all --bounded-tmp --bounded-result --measure-peak --workers 2 --seed 2027 --require-full-score

docker run --rm --mount "type=bind,source=$PWD,target=/workspace" -w /workspace gradle:9.9.3-jdk25-noble bash ./gradlew --no-daemon spotlessCheck verifyArchitectureBoundaries test
python3 -X utf8 -m unittest discover -s scripts/competition -p 'test_*.py'
```

## Wyniki i testy

Solver zapisuje `result.json` poza repozytorium. Aby rozwiązać inne zadanie, zmień `INPUT_FILE` na ścieżkę własnego pliku JSON. Na Linuxie wejście musi być czytelne, a katalog wyniku zapisywalny przez UID 10000. Operator wymaga nowego katalogu `--out`; wybór TV i nazwy drużyn muszą odpowiadać wejściu.

`FEASIBLE` oznacza poprawny terminarz, `INFEASIBLE_PROVEN` — udowodnioną sprzeczność, `UNKNOWN` — brak rozstrzygnięcia, a `INVALID_INPUT` — odrzucone dane. Pole `conflict`, jeśli dostępne, wskazuje sprzeczne reguły.

Testy publiczne korzystają z niezależnego walidatora PZPN. Opcja `--require-full-score` sprawdza pełne 195 punktów; poprawność 45/45 odpowiedzi nie gwarantuje maksymalnej oceny optymalizacji. Testy nie wysyłają zgłoszeń do API.

## Dokumentacja


- [Licencja MIT](LICENSE)
