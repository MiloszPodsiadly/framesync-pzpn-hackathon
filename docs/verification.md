# Weryfikacja offline

[Instrukcja uruchomienia](../README.md) pokazuje, jak zbudować obraz `framesync:final` i ustawić `PACKAGE` na katalog pakietu organizatora. Wyniki weryfikacji zapisuj w świeżym katalogu poza repozytorium.

## Pięć grup

| Grupa | Co sprawdza |
|---|---|
| Reguły | Walidator sprawdza wybór TV i odrzuca mecz z odwróconym gospodarzem. |
| Integracja | Operator uruchamia solver z plikiem JSON, pokazuje terminarz i macierz dom/wyjazd oraz eksportuje CSV. |
| Sprzeczność | Walidator sprawdza dowód sprzeczności, a operator pokazuje identyfikatory reguł. |
| Własności | Pięć zadań bazowych przechodzi też dwie kontrole po zmianie identyfikatorów i kolejności danych. |
| Czas i zapis | Test sprawdza limit czasu oraz możliwość odczytu poprawnego wyniku zapisanego przed celowym zatrzymaniem kontenera. |

## Polecenia PowerShell

```powershell
# Pięć grup, raporty w nowym katalogu
python -X utf8 scripts/competition/verify-delivery.py --package-root $PACKAGE --image framesync:final --out ../framesync-work/verification-run

# Pełny zestaw publiczny
python -X utf8 scripts/run-pzpn-public-tests.py --package-root $PACKAGE --image framesync:final --suite all --bounded-tmp --bounded-result --measure-peak --workers 2 --seed 2027 --require-full-score

# Opcjonalny pomiar rozmiaru i sprzeczności na generowanych wejściach
python -X utf8 scripts/competition/scale-tests.py --package-root $PACKAGE --image framesync:final --measure-peak
```

## Polecenia Bash

```bash
# Pięć grup, raporty w nowym katalogu
python3 -X utf8 scripts/competition/verify-delivery.py --package-root "$PACKAGE" --image framesync:final --out ../framesync-work/verification-run

# Pełny zestaw publiczny
python3 -X utf8 scripts/run-pzpn-public-tests.py --package-root "$PACKAGE" --image framesync:final --suite all --bounded-tmp --bounded-result --measure-peak --workers 2 --seed 2027 --require-full-score

# Opcjonalny pomiar rozmiaru i sprzeczności na generowanych wejściach
python3 -X utf8 scripts/competition/scale-tests.py --package-root "$PACKAGE" --image framesync:final --measure-peak
```

`--require-full-score` sprawdza pięć zadań kwalifikacyjnych, komplet 45 poprawnych wyników i pełną ocenę publiczną. Jeśli potrzebujesz osobnego zestawu wyników i manifestu, dodaj `--results-dir` ze świeżą ścieżką poza repozytorium. `--report` zapisuje raport pod wskazaną nową ścieżką.
