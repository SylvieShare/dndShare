"""Build the same sheet engine for the requested host. No downloaded dependencies."""
import os
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]


def build(target, arch, path, mode, **environment):
    path.parent.mkdir(parents=True, exist_ok=True)
    package = "web" if target == "js" else "native"
    cmd = ["go", "build", "-trimpath", "-buildmode=" + mode]
    flags = "-s -w"
    if target == "android":
        flags += " -extldflags=-Wl,-z,max-page-size=16384"
    subprocess.run([*cmd, "-ldflags=" + flags, "-o", str(path), "./compose/engine/" + package],
                   cwd=ROOT, check=True, env=dict(os.environ, GOOS=target, GOARCH=arch,
                   CGO_ENABLED="0" if target == "js" else "1", **environment))


def android(out, ndk):
    host = {"darwin": "darwin-x86_64", "win32": "windows-x86_64", "linux": "linux-x86_64"}[sys.platform]
    clang = Path(ndk) / "toolchains/llvm/prebuilt" / host / "bin" / ("clang.exe" if os.name == "nt" else "clang")
    for abi, arch, triple in [
        ("arm64-v8a", "arm64", "aarch64-linux-android26"),
        ("armeabi-v7a", "arm", "armv7a-linux-androideabi26"),
        ("x86_64", "amd64", "x86_64-linux-android26"),
        ("x86", "386", "i686-linux-android26"),
    ]:
        build("android", arch, out / abi / "libdndsheet.so", "c-shared",
              CC=f'"{clang}" --target={triple}', **({"GOARM": "7"} if arch == "arm" else {}))


def web(out):
    build("js", "wasm", out / "sheet.wasm", "exe")
    goroot = subprocess.check_output(["go", "env", "GOROOT"], text=True, cwd=ROOT).strip()
    shutil.copyfile(Path(goroot) / "lib/wasm/wasm_exec.js", out / "sheet-go.js")


def ios(out, sdk, minimum):
    suffix = {"iphoneos": "", "iphonesimulator": "-simulator"}[sdk]
    target = f"arm64-apple-ios{minimum}{suffix}"
    def sdk_tool(*args):
        return subprocess.check_output(["xcrun", "--sdk", sdk, *args], text=True).strip()
    compiler = sdk_tool("-f", "clang")
    sysroot = sdk_tool("--show-sdk-path")
    build("ios", "arm64", out / "libdndsheet.a", "c-archive", SDKROOT=sysroot,
          CC=f'"{compiler}" -target {target} -isysroot "{sysroot}"')


if __name__ == "__main__":
    {"android": android, "web": web, "ios": ios}[sys.argv[1]](Path(sys.argv[2]).resolve(), *sys.argv[3:])
