"""Install two debug-signed versions on a fresh emulator and run the installed upgrade test."""
import argparse
from pathlib import Path
import subprocess

from run_process_restart import ADB, PACKAGE, run_probe


def install(build, replace=False):
    apks = (
        build / "outputs/apk/debug/app-debug.apk",
        build / "outputs/apk/androidTest/debug/app-debug-androidTest.apk",
    )
    for apk in apks:
        options = ["-r"] if replace else []
        subprocess.run(ADB + ["install", "-t", *options, str(apk)], check=True, timeout=120)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("old_build", type=Path)
    args = parser.parse_args()

    for package in (PACKAGE, f"{PACKAGE}.test"):
        status = subprocess.run(ADB + ["shell", "pm", "path", package],
                                capture_output=True, text=True, check=False, timeout=30)
        if any(line.startswith("package:") for line in status.stdout.splitlines()):
            raise RuntimeError("Upgrade must start on a fresh emulator")

    install(args.old_build)
    run_probe("prepare")
    install(Path("app/build"), replace=True)
    run_probe("verifyUpgrade")
    print("Signed Android upgrade preserved the pre-existing catalog favorite, mode, PDF and reading position.",
          flush=True)


if __name__ == "__main__":
    main()
