# FrameSync · TeamMi

FrameSync układa terminarze ligowe w stabilnym formacie JSON. Silnik CP-SAT uwzględnia m.in. wybory telewizji, reguły bezpieczeństwa i ograniczenia gry u siebie. Operator terminala pozwala zmienić wybór TV, przeliczyć terminarz, obejrzeć macierz dom/wyjazd i zapisać CSV.

## Budowa i uruchomienie

Potrzebujesz Dockera z kontenerami Linux. Polecenia operatora i walidacji wymagają też Pythona 3.10 lub nowszego. Rozpakuj pakiet konkursowy do `.datasets/pzpnvol2/pzpn2026`, tak aby katalog zawierał `tests/index.json` i moduł `validator`. Skrypty walidacji przyjmują również `--package-root`.

```sh
docker build -t framesync-competition:candidate .
```

Budowa pobiera przypiętą dystrybucję Gradle 9.9.3 i zależności, jeśli brakuje ich w cache. Obraz wykonawczy korzysta z Javy 25 i rozpakowanych bibliotek OR-Tools. Uruchomienie działa bez sieci. Główny `Dockerfile` buduje ze źródeł. `Dockerfile.competition` obsługuje zgodność z lokalnym obiegiem opartym na wcześniej wykonanym `:backend:offline-runner:installDist`.

Bezpośrednie uruchomienie w PowerShell zapisuje wynik w nowym katalogu. Ścieżka `/result` jest tu bind mountem hosta. Zestaw weryfikacyjny poniżej sprawdza wykonanie także z limitem 4 MiB na tym montowaniu.

```powershell
$source = (Resolve-Path .datasets/pzpnvol2/pzpn2026/tests/base/base_01.input.json).Path
$output = (New-Item -ItemType Directory .tools/competition-checks/direct-run).FullName
docker run --rm --network none --cpus=2 --memory=1g --memory-swap=1g --pids-limit=128 `
  --read-only --user 10000:10000 --tmpfs /tmp:rw,noexec,nosuid,nodev,size=64m,mode=1777 `
  --mount "type=bind,source=$source,target=/task/input.json,readonly" `
  --mount "type=bind,source=$output,target=/result" `
  framesync-competition:candidate --input /task/input.json --output /result/result.json
```

Na hoście Linux katalog montowany do `/result` musi mieć prawo zapisu dla UID 10000. Operator i zestaw weryfikacyjny przygotowują własne katalogi wynikowe.

## Operator terminala

Przykład przenosi mecz Legia–Wisla do kolejki 2 i ustawia Legię jako gospodarza. Polecenie `tv` zastępuje wybór o tym samym identyfikatorze albo dodaje nowy. Każde przeliczenie wymaga świeżego katalogu wskazanego przez `--out`.

```sh
python -X utf8 scripts/competition/operate.py tv .datasets/pzpnvol2/pzpn2026/tests/base/base_01.input.json --id TV1 --round 2 --first Legia --second Wisla --home Legia --out .tools/competition-checks/demo-tv
python -X utf8 scripts/competition/operate.py show .tools/competition-checks/demo-tv/input.json .tools/competition-checks/demo-tv/result/result.json
python -X utf8 scripts/competition/operate.py csv .tools/competition-checks/demo-tv/result/result.json .tools/competition-checks/demo-tv/fixtures.csv
python -X utf8 scripts/competition/operate.py solve .datasets/pzpnvol2/pzpn2026/tests/K19/K19_01.input.json --out .tools/competition-checks/demo-conflict
```

## Weryfikacja

Pełna kontrola uruchamia każde oryginalne wejście publiczne w oddzielnym kontenerze. Oficjalny walidator sprawdza wynik po zakończeniu procesu. Parametr `--require-full-score` wymaga 45 poprawnych wyników, pięciu zaliczonych bazowych i pełnego publicznego wyniku 195 pkt. Do powtórki wybierz świeżą ścieżkę raportu i świeży katalog wyników.

```sh
python -X utf8 scripts/run-pzpn-public-tests.py --suite all --image framesync-competition:candidate --bounded-tmp --bounded-result --measure-peak --workers 2 --seed 2027 --require-full-score --report public-report.json --results-dir public-results
```

Testy Javy wymagają JDK 25. Na Windows odpowiednikiem `./gradlew` jest `gradlew.bat`. Do testów w Linux Docker użyj obrazu `gradle:9.9.3-jdk25-noble`.

```sh
./gradlew --no-daemon spotlessCheck verifyArchitectureBoundaries test
python -X utf8 -m unittest discover -s scripts/competition -p "test_*.py"
```

Weryfikacja pięciu grup uruchamia operatora na prawdziwym wyniku, permutacje wejść i próbę zatrzymania solvera po zapisie.

```sh
python -X utf8 scripts/competition/verify-delivery.py --out .tools/competition-checks/verification-run
```

## Architektura i diagnostyka

Silnik pracuje na drużynach i kolejkach. Planowanie godzin, stadionów i sędziów wykracza poza ten interfejs. [Architektura](docs/architecture.md) · [Weryfikacja](docs/verification.md)

Reguła zakazu gry u siebie przechodzi od pola `home_forbidden` w `OfficialRequestParser` przez `OfficialOfflineRunner.toRoundOnlyProblem` do `RoundRestriction.HomeWindow`. `RoundModel` wymusza zakaz, a `RoundScheduleValidator` sprawdza go niezależnie w gotowym terminarzu. Przy dodawaniu reguły zachowaj jej identyfikator i przetestuj spełnienie, naruszenie oraz konflikt z innym ograniczeniem.

| Status | Znaczenie |
|---|---|
| `FEASIBLE` | Poprawny terminarz. Punkty zależą też od jakości. |
| `INFEASIBLE_PROVEN` | Pełny model udowodnił sprzeczność. Pole `conflict`, jeśli dostępne, podaje identyfikatory reguł. |
| `UNKNOWN` | W dostępnym czasie solver nie rozstrzygnął zadania. |
| `INVALID_INPUT` | Dane wejściowe odrzucono. Powód jest w polu `reason`. |

Kod jest dostępny na licencji MIT. [Licencja](LICENSE)
