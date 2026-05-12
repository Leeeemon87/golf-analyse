import shutil
import sys
from pathlib import Path


PLAYERS = {
    "rory": "rory_mcilroy",
    "rory_mcilroy": "rory_mcilroy",
    "tiger": "tiger_woods",
    "tiger_woods": "tiger_woods",
    "nelly": "nelly_korda",
    "nelly_korda": "nelly_korda",
    "annika": "annika_sorenstam",
    "annika_sorenstam": "annika_sorenstam",
    "stuart": "stuart_appleby",
    "stuart_appleby": "stuart_appleby",
    "ernie": "ernie_els",
    "ernie_els": "ernie_els",
}


def main() -> int:
    if len(sys.argv) != 3:
        print("Usage: python backend/tools/import_pro_reference.py <rory|tiger|nelly> <image_path>")
        return 2

    player_key = sys.argv[1].lower()
    source = Path(sys.argv[2]).expanduser().resolve()
    player_dir = PLAYERS.get(player_key)
    if player_dir is None:
        print(f"Unknown player: {sys.argv[1]}")
        return 2
    if not source.exists():
        print(f"Image not found: {source}")
        return 2

    target_dir = Path(__file__).resolve().parents[1] / "assets" / "pro_refs" / player_dir
    target_dir.mkdir(parents=True, exist_ok=True)
    target = target_dir / "sequence.jpg"
    shutil.copyfile(source, target)
    print(f"Imported {player_dir}: {target}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
