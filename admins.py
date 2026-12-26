"""One-time, local opt-in for the Onecraft installation. Never trust login names."""
import re
import sys
from uuid import UUID

NAMES = ("Nyam_C", "masato_boy")
LOOKUP = "https://api.minecraftservices.com/minecraft/profile/lookup/name/"


def resolve(name, download):
    data = download(LOOKUP + name)
    if (not isinstance(data, dict) or not isinstance(data.get("name"), str)
            or data["name"].lower() != name.lower() or not isinstance(data.get("id"), str)
            or not re.fullmatch("[a-fA-F0-9]{32}", data["id"])):
        raise ValueError(f"Java 版のプロフィールを確認できませんでした: {name}")
    uid = UUID(hex=data["id"])
    if uid.version != 4:
        raise ValueError(f"Java 版の UUID を確認できませんでした: {name}")
    return f"{uid} {data['name']}"


def prepare(server, enabled, download, atomic):
    directory = server / "plugins/OnecraftWorld"
    target = directory / "founders.txt"
    skip = directory / ".no-founders"
    if target.exists() or (directory / ".ops-issued").exists():
        return
    if not enabled:
        if skip.exists() or not sys.stdin.isatty():
            return
        answer = input(f"{' と '.join(NAMES)} を OP と参加許可リストに追加し、"
                       "共同国王として Onecraft を作成しますか？ [yes/N] > ")
        if answer.strip() != "yes":
            atomic(skip, "disabled\n")
            return
    profiles = [resolve(name, download) for name in NAMES]
    if profiles[0].split()[0] == profiles[1].split()[0]:
        raise ValueError("管理者の UUID が重複しています")
    # Commit both identities together. Subsequent boots never follow a recycled name.
    atomic(target, "\n".join(profiles) + "\n")
