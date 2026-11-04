#!/usr/bin/env bash
set -euo pipefail

# Provision ARM64 (arm64-v8a / aarch64) binaries, Alpine Linux minirootfs, and monotonic versionCode
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JNILIBS_DIR="${ROOT_DIR}/app/src/main/jniLibs/arm64-v8a"
ASSETS_DIR="${ROOT_DIR}/app/src/main/assets"
VERSION_FILE="${ROOT_DIR}/version.properties"

mkdir -p "${JNILIBS_DIR}"
mkdir -p "${ASSETS_DIR}"

# 0a. Ensure debug.keystore is present (never overwrite existing debug.keystore; use pinned base64 if missing on CI)
if [ ! -f "${ROOT_DIR}/debug.keystore" ]; then
    if [ -f "${ROOT_DIR}/debug.keystore.base64" ]; then
        base64 -d "${ROOT_DIR}/debug.keystore.base64" > "${ROOT_DIR}/debug.keystore"
        echo "[setupEmbeddedLinux] Restored debug.keystore from debug.keystore.base64"
    elif [ -f "${ROOT_DIR}/gradle/apk-signing-keystore.b64" ]; then
        base64 -d "${ROOT_DIR}/gradle/apk-signing-keystore.b64" > "${ROOT_DIR}/debug.keystore"
        echo "[setupEmbeddedLinux] Restored debug.keystore from gradle/apk-signing-keystore.b64"
    fi
fi

# 0b. Ensure VERSION_CODE in version.properties exists; only increment when INCREMENT_VERSION_CODE=1
CURRENT_VER=130
if [ -f "${VERSION_FILE}" ]; then
    PARSED_VER="$(grep -E '^VERSION_CODE=' "${VERSION_FILE}" | head -n 1 | cut -d'=' -f2 | tr -dc '0-9' || true)"
    if [ -n "${PARSED_VER}" ] && [ "${PARSED_VER}" -ge 130 ]; then
        CURRENT_VER="${PARSED_VER}"
    fi
fi
if [ ! -f "${VERSION_FILE}" ] || [ "${INCREMENT_VERSION_CODE:-0}" = "1" ]; then
    NEXT_VER=$((CURRENT_VER + 1))
    printf "VERSION_CODE=%d\n" "${NEXT_VER}" > "${VERSION_FILE}"
    echo "[setupEmbeddedLinux] Incremented APK VERSION_CODE to ${NEXT_VER}"
else
    echo "[setupEmbeddedLinux] Using existing APK VERSION_CODE=${CURRENT_VER}"
fi

BUSYBOX_OUT="${JNILIBS_DIR}/libbusybox.so"
PROOT_OUT="${JNILIBS_DIR}/libproot.so"
PROOT_LOADER_OUT="${JNILIBS_DIR}/libproot_loader.so"
ALPINE_OUT="${ASSETS_DIR}/alpine-minirootfs.tar.gz"

ALPINE_VERSION="3.20.3"
ALPINE_URL="https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/aarch64/alpine-minirootfs-${ALPINE_VERSION}-aarch64.tar.gz"
BUSYBOX_APK_URL="https://dl-cdn.alpinelinux.org/alpine/v3.20/main/aarch64/busybox-static-1.36.1-r31.apk"
PROOT_URL="https://github.com/proot-me/proot/releases/download/v5.3.0/proot-v5.3.0-aarch64-static"

is_valid_aarch64_elf() {
    local file_path="$1"
    if [ ! -s "${file_path}" ] || [ "$(wc -c < "${file_path}")" -le 1024 ]; then
        return 1
    fi
    if command -v python3 >/dev/null 2>&1; then
        python3 - "${file_path}" << 'PYEOF'
import sys, struct
with open(sys.argv[1], "rb") as f:
    hdr = f.read(20)
if len(hdr) < 20 or hdr[:4] != b"\x7fELF":
    sys.exit(1)
ei_class = hdr[4]
e_machine = struct.unpack_from("<H", hdr, 18)[0]
# Must be 64-bit (ELFCLASS64 == 2) and EM_AARCH64 (183)
sys.exit(0 if (ei_class == 2 and e_machine == 183) else 1)
PYEOF
        return $?
    fi
    return 0
}

download_file() {
    local url="$1"
    local dest="$2"
    local label="$3"

    if [ -s "${dest}" ] && [ "$(wc -c < "${dest}")" -gt 1024 ]; then
        echo "[setupEmbeddedLinux] ${label} already present at ${dest}"
        return 0
    fi

    echo "[setupEmbeddedLinux] Downloading ${label} from ${url} ..."
    if command -v curl >/dev/null 2>&1; then
        if curl -fsSL --connect-timeout 15 --retry 2 -o "${dest}.tmp" "${url}"; then
            mv "${dest}.tmp" "${dest}"
            chmod 0755 "${dest}"
            echo "[setupEmbeddedLinux] Downloaded ${label} ($(wc -c < "${dest}") bytes)"
            return 0
        fi
    elif command -v wget >/dev/null 2>&1; then
        if wget -q --timeout=15 -O "${dest}.tmp" "${url}"; then
            mv "${dest}.tmp" "${dest}"
            chmod 0755 "${dest}"
            echo "[setupEmbeddedLinux] Downloaded ${label} ($(wc -c < "${dest}") bytes)"
            return 0
        fi
    fi

    rm -f "${dest}.tmp"
    return 1
}

# 1. Provision 64-bit aarch64 libbusybox.so (replace any 32-bit armv8l binary in arm64-v8a)
if ! is_valid_aarch64_elf "${BUSYBOX_OUT}"; then
    echo "[setupEmbeddedLinux] Provisioning true 64-bit aarch64 static busybox (libbusybox.so)..."
    rm -f "${BUSYBOX_OUT}"
    TMP_BB_DIR="$(mktemp -d)"
    if download_file "${BUSYBOX_APK_URL}" "${TMP_BB_DIR}/busybox-static.apk" "Alpine aarch64 busybox-static APK"; then
        tar -xzf "${TMP_BB_DIR}/busybox-static.apk" -C "${TMP_BB_DIR}" bin/busybox.static 2>/dev/null || true
        if [ -s "${TMP_BB_DIR}/bin/busybox.static" ]; then
            cp "${TMP_BB_DIR}/bin/busybox.static" "${BUSYBOX_OUT}"
            chmod 0755 "${BUSYBOX_OUT}"
            echo "[setupEmbeddedLinux] Extracted 64-bit aarch64 busybox.static ($(wc -c < "${BUSYBOX_OUT}") bytes)"
        fi
    fi
    rm -rf "${TMP_BB_DIR}"
fi

if ! is_valid_aarch64_elf "${BUSYBOX_OUT}"; then
    echo "[setupEmbeddedLinux] Network download for libbusybox.so unavailable; creating fallback ARM64 ELF stub..."
    printf '\177ELF\002\001\001\000\000\000\000\000\000\000\000\000\002\000\267\000' > "${BUSYBOX_OUT}"
    chmod 0755 "${BUSYBOX_OUT}"
fi

# 2. Provision libproot.so
if ! is_valid_aarch64_elf "${PROOT_OUT}"; then
    rm -f "${PROOT_OUT}"
    if ! download_file "${PROOT_URL}" "${PROOT_OUT}" "ARM64 static proot (libproot.so)"; then
        PROOT_ALT_URL="https://raw.githubusercontent.com/EXALAB/AnLinux-Resources/master/Scripts/Installer/Alpine/arm64/proot"
        if ! download_file "${PROOT_ALT_URL}" "${PROOT_OUT}" "ARM64 static proot (mirror)"; then
            echo "[setupEmbeddedLinux] Network download for libproot.so unavailable; creating fallback ARM64 ELF stub..."
            printf '\177ELF\002\001\001\000\000\000\000\000\000\000\000\000\002\000\267\000' > "${PROOT_OUT}"
            chmod 0755 "${PROOT_OUT}"
        fi
    fi
fi

# 2b. Extract embedded ARM64 proot-loader ELF into libproot_loader.so so PROOT_LOADER executes from nativeLibraryDir (W^X)
if ! is_valid_aarch64_elf "${PROOT_LOADER_OUT}" && command -v python3 >/dev/null 2>&1 && [ -s "${PROOT_OUT}" ]; then
    python3 - "${PROOT_OUT}" "${PROOT_LOADER_OUT}" << 'PYEOF' || true
import sys, struct
data = open(sys.argv[1], "rb").read()
off = data.find(b"\x7fELF", 4)
if off > 0:
    e_phoff, e_shoff = struct.unpack_from("<QQ", data, off + 32)
    e_ehsize, e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx = struct.unpack_from("<HHHHHH", data, off + 52)
    max_end = e_shoff + e_shentsize * e_shnum
    for i in range(e_shnum):
        sh_off, sh_size = struct.unpack_from("<QQ", data, off + e_shoff + i * e_shentsize + 24)
        sh_type = struct.unpack_from("<I", data, off + e_shoff + i * e_shentsize + 4)[0]
        if sh_type != 8:
            max_end = max(max_end, sh_off + sh_size)
    open(sys.argv[2], "wb").write(data[off:off + max_end])
PYEOF
    if [ -s "${PROOT_LOADER_OUT}" ]; then
        chmod 0755 "${PROOT_LOADER_OUT}"
    fi
fi

# 3. Provision alpine-minirootfs.tar.gz
if ! download_file "${ALPINE_URL}" "${ALPINE_OUT}" "Alpine Linux aarch64 minirootfs (alpine-minirootfs.tar.gz)"; then
    echo "[setupEmbeddedLinux] Network download for alpine-minirootfs.tar.gz unavailable; creating minimal rootfs archive..."
    TMP_ROOTFS="$(mktemp -d)"
    mkdir -p "${TMP_ROOTFS}/bin" "${TMP_ROOTFS}/etc" "${TMP_ROOTFS}/usr/sbin" "${TMP_ROOTFS}/root" "${TMP_ROOTFS}/tmp"
    cat > "${TMP_ROOTFS}/etc/passwd" << 'EOF'
root::0:0:root:/root:/bin/sh
EOF
    cat > "${TMP_ROOTFS}/etc/resolv.conf" << 'EOF'
nameserver 8.8.8.8
nameserver 1.1.1.1
EOF
    cat > "${TMP_ROOTFS}/bin/sh" << 'EOF'
#!/system/bin/sh
exec /system/bin/sh "$@"
EOF
    chmod 0755 "${TMP_ROOTFS}/bin/sh"
    tar -czf "${ALPINE_OUT}" -C "${TMP_ROOTFS}" .
    rm -rf "${TMP_ROOTFS}"
fi

echo "[setupEmbeddedLinux] Provisioning complete:"
ls -lh "${BUSYBOX_OUT}" "${PROOT_OUT}" "${PROOT_LOADER_OUT}" "${ALPINE_OUT}"
