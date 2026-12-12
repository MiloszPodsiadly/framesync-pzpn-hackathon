# Architektura FrameSync

| Moduł | Odpowiedzialność | Zależności projektowe |
|---|---|---|
| `backend/domain` | Zespoły, format rozgrywek, kolejki, ograniczenia i wyniki | Brak |
| `backend/application` | Port solvera, wspólny limit czasu, niezależna walidacja i ocena terminarza | Domena |
| `backend/scheduling-engine` | Model CP-SAT, ograniczenia, cele, naprawy i analiza sprzeczności | Domena i aplikacja |
| `backend/offline-runner` | Kontrakty plikowe JSON, walidacja wejścia, publikacja wyniku | Domena, aplikacja, silnik |

Operator terminala uruchamia oficjalne wejście `--input` i `--output` w lokalnym kontenerze. Zapisuje kopię wejścia ze zmienionym wyborem TV i wyświetla wynik po zakończeniu solvera. Walidator publiczny działa po stronie skryptu weryfikacji, z dostępem do oficjalnych danych porównawczych.

W modelu parzysta liga rozgrywa jeden mecz na drużynę w kolejce. W formacie nieparzystym drużyna może pauzować. Druga część sezonu lustrzanego odwraca role gospodarza i gościa w zmiennych pierwszej części. Cel K3 liczy przerwy w naprzemiennej grze u siebie i na wyjeździe, z uwzględnieniem granicy części sezonu. W K23 solver zachowuje rozegrane kolejki i maksymalizuje liczbę pozycji z poprzedniego terminarza zgodnych z nowymi regułami.

Model ograniczony do części terminów lub orientacji służy do poprawiania znalezionego terminarza. Dowód braku rozwiązania pełnej instancji pochodzi z pełnego modelu. Najlepszy wynik przechodzi niezależne sprawdzenie przed zapisem. Runner publikuje plik przez przeniesienie pliku tymczasowego z katalogu wynikowego, co umożliwia odczyt kompletnego wyniku podczas pracy solvera.

Java 25, Gradle 9.9.3 oraz zależności są przypięte w wrapperze, katalogu wersji i lockfile'ach. Spring BOM dostarcza metadane wersji Jacksona i narzędzi testowych. Zależności wykonawcze obrazu obejmują solver, JSON i biblioteki natywne. Granice importów i zależności sprawdza `verifyArchitectureBoundaries`.
