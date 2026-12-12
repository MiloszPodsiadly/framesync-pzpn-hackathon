#!/usr/bin/env python3
"""Terminal operator for the competition file protocol."""

import argparse
import csv
import json
import os
from pathlib import Path
import subprocess
import sys
import uuid


def read_object(path):
    with path.open(encoding="utf-8-sig") as source:
        value = json.load(source)
    if not isinstance(value, dict):
        raise ValueError(f"{path.name} musi zawierać obiekt JSON")
    return value


def roster(instance):
    teams = instance.get("teams")
    legs = instance.get("legs", 1)
    if not isinstance(teams, list) or not 2 <= len(teams) <= 25 or not all(
        isinstance(team, str) and team.strip() for team in teams
    ) or legs not in (1, 2):
        raise ValueError("Nieprawidłowa lista drużyn lub liczba rund rozgrywek")
    return teams, (len(teams) - int(len(teams) % 2 == 0)) * legs


def edit_tv(instance, args):
    teams, rounds = roster(instance)
    pair = [args.first, args.second]
    if pair[0] == pair[1] or any(team not in teams for team in pair):
        raise ValueError("Wybierz dwie różne drużyny z wejścia")
    if not 1 <= args.round <= rounds or (args.home is not None and args.home not in pair):
        raise ValueError("Sprawdź numer kolejki i drużynę gospodarza")
    picks = instance.setdefault("tv_picks", [])
    if not isinstance(picks, list) or any(not isinstance(pick, dict) for pick in picks):
        raise ValueError("Lista wyborów TV musi być tablicą obiektów")
    pick = {"id": args.id, "round": args.round, "teams": pair}
    if args.home is not None:
        pick["home"] = args.home
    if sum(previous.get("id") == args.id for previous in picks) > 1:
        raise ValueError(f"Wejście zawiera zduplikowany identyfikator {args.id}")
    for index, previous in enumerate(picks):
        if previous.get("id") == args.id:
            picks[index] = pick
            return
    picks.append(pick)


def calculate(instance, directory, image):
    directory = directory.resolve()
    directory.mkdir(parents=True)
    source = directory / "input.json"
    source.write_text(json.dumps(instance, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    output = directory / "result"
    output.mkdir()
    if os.name != "nt":
        source.chmod(0o644)
        output.chmod(0o777)
    name = "framesync-operator-" + uuid.uuid4().hex[:16]
    command = [
        "docker", "run", "--rm", "--pull=never", "--name", name, "--network", "none", "--read-only",
        "--user", "10000:10000", "--cpus=2", "--memory=1g", "--memory-swap=1g",
        "--pids-limit=128", "--tmpfs", "/tmp:rw,noexec,nosuid,nodev,size=64m,mode=1777",
        "--mount", f"type=bind,source={source},target=/task/input.json,readonly",
        "--mount", f"type=bind,source={output},target=/result",
        image, "--input", "/task/input.json", "--output", "/result/result.json",
    ]
    try:
        completed = subprocess.run(command, capture_output=True, timeout=70)
    except subprocess.TimeoutExpired as error:
        subprocess.run(["docker", "kill", name], capture_output=True, timeout=5, check=False)
        raise ValueError("Przekroczono limit oczekiwania na kontener") from error
    if completed.returncode != 0:
        detail = completed.stderr.decode("utf-8", errors="replace").strip()
        raise ValueError(detail or f"Kontener zakończył pracę z kodem {completed.returncode}")
    result = output / "result.json"
    if not result.is_file():
        raise ValueError("Solver zakończył pracę bez pliku wyniku")
    return result


def describe(result):
    status = result.get("status")
    labels = {
        "FEASIBLE": "Obliczono harmonogram",
        "INFEASIBLE_PROVEN": "Sprzeczne ograniczenia. Solver udowodnił brak harmonogramu.",
        "UNKNOWN": "Brak rozstrzygnięcia w dostępnym czasie.",
        "INVALID_INPUT": "Wejście odrzucone.",
    }
    if status not in labels:
        raise ValueError("Nieznany status w pliku wyniku")
    print(f"{labels[status]} ({status})")
    if status == "INFEASIBLE_PROVEN":
        if result.get("conflict"):
            print("Identyfikatory ograniczeń:", ", ".join(result["conflict"]))
        else:
            print("Solver zwrócił dowód bez listy identyfikatorów reguł.")
    if result.get("reason"):
        print(result["reason"])
    return status


def fixtures(result):
    if result.get("status") != "FEASIBLE":
        raise ValueError("Widok i eksport wymagają wykonalnego harmonogramu")
    games = result.get("matches")
    if not isinstance(games, list) or not games:
        raise ValueError("Plik wyniku nie zawiera meczów")
    return sorted(
        ((game["round"], game["home"], game["away"]) for game in games),
        key=lambda game: (game[0], game[1], game[2]),
    )


def show(instance, result):
    if describe(result) != "FEASIBLE":
        return
    teams, rounds = roster(instance)
    venue = {}
    for number, host, guest in fixtures(result):
        print(f"Kolejka {number:2}  {host} – {guest}")
        venue[number, host] = "H"
        venue[number, guest] = "A"
    print("\nMacierz meczów domowych i wyjazdowych (H dom, A wyjazd, - pauza)")
    width = max(len("Drużyna"), *(len(team) for team in teams))
    print(f"{'Drużyna':<{width}} " + " ".join(f"{r:>2}" for r in range(1, rounds + 1)))
    for team in teams:
        cells = " ".join(f"{venue.get((r, team), '-'):>2}" for r in range(1, rounds + 1))
        print(f"{team:<{width}} {cells}")


def csv_name(team):
    return "'" + team if team.lstrip().startswith(("=", "+", "-", "@")) else team


def export(result, destination):
    matches = fixtures(result)
    with destination.open("x", encoding="utf-8-sig", newline="") as stream:
        writer = csv.writer(stream)
        writer.writerow(["kolejka", "gospodarz", "gość"])
        writer.writerows((number, csv_name(host), csv_name(guest)) for number, host, guest in matches)


def main(argv=None):
    parser = argparse.ArgumentParser(description="FrameSync, operator harmonogramu")
    commands = parser.add_subparsers(dest="action", required=True)
    for action, description in (("solve", "Przelicz wejście"), ("tv", "Ustaw wybór TV i przelicz")):
        command = commands.add_parser(action, help=description)
        command.add_argument("input", type=Path)
        command.add_argument("--out", type=Path, required=True, help="Nowy katalog wynikowy")
        command.add_argument("--image", default="framesync-competition:candidate")
        if action == "tv":
            command.add_argument("--id", required=True)
            command.add_argument("--round", type=int, required=True)
            command.add_argument("--first", required=True)
            command.add_argument("--second", required=True)
            command.add_argument("--home")
    display = commands.add_parser("show", help="Pokaż mecze, macierz H/A albo sprzeczność")
    display.add_argument("input", type=Path)
    display.add_argument("result", type=Path)
    csv_parser = commands.add_parser("csv", help="Zapisz mecze do nowego pliku CSV")
    csv_parser.add_argument("result", type=Path)
    csv_parser.add_argument("destination", type=Path)
    args = parser.parse_args(argv)
    try:
        if args.action == "show":
            show(read_object(args.input), read_object(args.result))
        elif args.action == "csv":
            export(read_object(args.result), args.destination)
        else:
            instance = read_object(args.input)
            if args.action == "tv":
                edit_tv(instance, args)
            path = calculate(instance, args.out, args.image)
            print(path)
            if describe(read_object(path)) not in {"FEASIBLE", "INFEASIBLE_PROVEN"}:
                return 1
    except (OSError, ValueError, KeyError, TypeError, subprocess.SubprocessError) as error:
        print(f"Błąd: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
