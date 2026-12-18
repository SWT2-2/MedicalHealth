#!/usr/bin/env bash
#
# Package the SWT3 source tree for submission.
#
# Behaviour:
#   - If a `rar` binary is available, produce deliverables/源码.rar.
#   - Otherwise print concrete installation instructions and fall back to deliverables/源码.zip.
#   - Always exclude .git/, SWT3-1/, target/, node_modules/, dist/, .env and deliverables/.
#   - Verify the archive listing before reporting success (no forbidden paths, key files present).
#
# Usage:
#   bash scripts/package-swt3-source.sh
#   bash scripts/package-swt3-source.sh --dry-run
#   OUT_DIR=/tmp/pkg bash scripts/package-swt3-source.sh
#
# This script never touches .gitignore, never commits, and never deletes source files.

set -Eeuo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"
OUT_DIR="${OUT_DIR:-$ROOT_DIR/deliverables}"
BASE_NAME="${BASE_NAME:-源码}"
RAR_PATH="$OUT_DIR/$BASE_NAME.rar"
ZIP_PATH="$OUT_DIR/$BASE_NAME.zip"

DRY_RUN=0

usage() {
    cat <<'USAGE'
Usage: bash scripts/package-swt3-source.sh [--dry-run]

Environment:
  OUT_DIR     output directory (default <repo>/deliverables)
  BASE_NAME   archive base name (default 源码)

Excludes:
  .git/  SWT3-1/  target/  node_modules/  __pycache__/  dist/  .env  deliverables/
USAGE
}

while (($# > 0)); do
    case "$1" in
        --dry-run) DRY_RUN=1 ;;
        -h|--help) usage; exit 0 ;;
        *) printf '[package][FAIL] unknown option: %s\n' "$1" >&2; exit 1 ;;
    esac
    shift
done

fail() {
    printf '[package][FAIL] %s\n' "$*" >&2
    exit 1
}

log() { printf '[package] %s\n' "$*"; }

[[ -f "$ROOT_DIR/README.md" ]] || fail "repository root not found: $ROOT_DIR"
[[ -d "$ROOT_DIR/backend-services" ]] || fail "backend-services directory missing"

EXCLUDES=(
    ".git"
    ".git/*"
    "SWT3-1"
    "SWT3-1/*"
    "target"
    "target/*"
    "*/target"
    "*/target/*"
    "node_modules"
    "node_modules/*"
    "*/node_modules"
    "*/node_modules/*"
    "__pycache__"
    "__pycache__/*"
    "*/__pycache__"
    "*/__pycache__/*"
    "*.pyc"
    "dist"
    "dist/*"
    "*/dist"
    "*/dist/*"
    ".env"
    "*/.env"
    "deliverables"
    "deliverables/*"
    "*.rar"
    "*.zip"
    "*.log"
)

HAS_RAR=0
if command -v rar >/dev/null 2>&1; then
    HAS_RAR=1
fi

print_rar_help() {
    cat >&2 <<'HELP'
[package] rar 未安装，已回退生成 zip。安装 rar 后重新运行即可生成 源码.rar：
  Ubuntu/Debian:  sudo apt-get update && sudo apt-get install -y rar
                  （若仓库无 rar 包，请启用 multiverse 或改用 RARLAB 官方包）
  Fedora:         sudo dnf install -y rar
  macOS:          brew install --cask rar
  官方下载：      https://www.rarlab.com/download.htm
  安装后确认：    rar --version
HELP
}

list_forbidden() {
    # Print archive entries that must never be shipped.
    awk '{ if ($0 ~ /(^|\/)(\.git|SWT3-1|target|node_modules|__pycache__|dist|deliverables)\// || $0 ~ /(^|\/)\.env$/ || $0 ~ /\.pyc$/) print $0 }'
}

verify_zip() {
    local archive="$1"
    local listing
    listing="$(zipinfo -1 "$archive")" || fail "无法读取 zip 清单: $archive"

    local bad
    bad="$(printf '%s\n' "$listing" | list_forbidden)"
    if [[ -n "$bad" ]]; then
        rm -f "$archive"
        printf '%s\n' "$bad" >&2
        fail "zip 包含被排除的路径，已删除产物"
    fi

    [[ "$(printf '%s\n' "$listing" | grep -cx 'README.md')" == "1" ]] || fail "zip 缺少 README.md"
    [[ "$(printf '%s\n' "$listing" | grep -cx 'scripts/smoke-swt3-agents.sh')" == "1" ]] \
        || fail "zip 缺少 scripts/smoke-swt3-agents.sh"
    [[ "$(printf '%s\n' "$listing" | grep -cx 'docs/api/T4-1-ai-triage-api.md')" == "1" ]] \
        || fail "zip 缺少 docs/api/T4-1-ai-triage-api.md"
    [[ "$(printf '%s\n' "$listing" | grep -cx 'backend-services/pom.xml')" == "1" ]] \
        || fail "zip 缺少 backend-services/pom.xml"

    log "zip 校验通过：$(printf '%s\n' "$listing" | wc -l | tr -d ' ') 个条目"
}

verify_rar() {
    local archive="$1"
    local listing
    listing="$(rar l -p- -c- "$archive")" || fail "无法读取 rar 清单: $archive"

    local bad
    bad="$(printf '%s\n' "$listing" | awk '{print $NF}' | list_forbidden)"
    if [[ -n "$bad" ]]; then
        rm -f "$archive"
        printf '%s\n' "$bad" >&2
        fail "rar 包含被排除的路径，已删除产物"
    fi
    log "rar 校验通过（未发现被排除路径）"
}

if [[ "$DRY_RUN" == "1" ]]; then
    log "DRY RUN — 不创建任何归档"
    log "仓库根目录: $ROOT_DIR"
    log "输出目录:   $OUT_DIR"
    log "rar 可用:   $([[ "$HAS_RAR" == "1" ]] && printf 'yes' || printf 'no')"
    log "将生成:     $([[ "$HAS_RAR" == "1" ]] && printf '%s' "$RAR_PATH" || printf '%s' "$ZIP_PATH")"
    log "排除项:     ${EXCLUDES[*]}"
    if [[ "$HAS_RAR" == "0" ]]; then
        print_rar_help
    fi
    exit 0
fi

mkdir -p "$OUT_DIR"

if [[ "$HAS_RAR" == "1" ]]; then
    rm -f "$RAR_PATH"
    rar_args=(a -r -idq -ep1)
    for pattern in "${EXCLUDES[@]}"; do
        rar_args+=("-x$pattern")
    done
    log "使用 rar 生成 $RAR_PATH"
    if ! (cd "$ROOT_DIR" && rar "${rar_args[@]}" "$RAR_PATH" .); then
        rm -f "$RAR_PATH"
        fail "rar 打包失败（命令返回非零），未回退 zip；请检查 rar 版本/权限后重试"
    fi
    [[ -s "$RAR_PATH" ]] || fail "rar 产物为空"
    verify_rar "$RAR_PATH"
    log "产物: $RAR_PATH ($(du -h "$RAR_PATH" | awk '{print $1}'))"
    log "提示: 源码包已排除 .env，提交前请确认没有其他本地密钥文件"
    exit 0
fi

print_rar_help
rm -f "$ZIP_PATH"
zip_args=(-r -q "$ZIP_PATH" .)
for pattern in "${EXCLUDES[@]}"; do
    zip_args+=(-x "$pattern")
done
log "使用 zip 生成 $ZIP_PATH"
if ! (cd "$ROOT_DIR" && zip "${zip_args[@]}"); then
    rm -f "$ZIP_PATH"
    fail "zip 打包失败"
fi
[[ -s "$ZIP_PATH" ]] || fail "zip 产物为空"
verify_zip "$ZIP_PATH"
log "产物: $ZIP_PATH ($(du -h "$ZIP_PATH" | awk '{print $1}'))"
log "提示: 源码包已排除 .env；正式提交如需 源码.rar，请安装 rar 后重跑本脚本"
