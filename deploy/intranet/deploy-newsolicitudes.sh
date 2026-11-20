#!/usr/bin/env bash
set -Eeuo pipefail
umask 077

usage() {
    printf 'Uso: %s intranet-AAAA.MM.DD.N [commit-o-referencia]\n' "${0##*/}"
    printf 'Construye y despliega el backend de Solicitudes en Intranet desde Git (HEAD por omisión).\n'
}

if [[ ${1:-} == --help ]]; then
    usage
    exit 0
fi
if [[ $# -lt 1 || $# -gt 2 || ! $1 =~ ^intranet-[0-9]{4}\.[0-9]{2}\.[0-9]{2}\.[0-9]+$ ]]; then
    usage >&2
    exit 2
fi

release=$1
script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
repo=$(git -C "$script_dir" rev-parse --show-toplevel)
revision=$(git -C "$repo" rev-parse --verify --end-of-options "${2:-HEAD}^{commit}")
remote=desarrollo@192.168.10.49
release_dir="/home/desarrollo/intranet/releases/$release"
image="newsolicitudes:$release"
work_dir=$(mktemp -d)
trap 'rm -rf -- "$work_dir"' EXIT

printf 'Entrega %s del commit %s a %s\n' "$release" "$revision" "$remote"
archive="$work_dir/newsolicitudes.tar"
mkdir "$work_dir/source"
git -C "$repo" archive "$revision" -- Dockerfile .mvn mvnw pom.xml src |
    tar -xf - -C "$work_dir/source"
docker build --tag "$image" \
    --label "org.opencontainers.image.version=$release" \
    --label "org.opencontainers.image.revision=$revision" \
    "$work_dir/source"
docker save --output "$archive" "$image"
(cd "$work_dir" && sha256sum newsolicitudes.tar > newsolicitudes.sha256)

cat > "$work_dir/manifest.json" <<MANIFEST
{
  "release": "$release",
  "services": [
    {
      "directory": "new-solicitudes",
      "container": "new-solicitudes-container",
      "repository": "newsolicitudes",
      "image": "$image",
      "commit": "$revision",
      "port": 8081,
      "health": "/actuator/health"
    }
  ]
}
MANIFEST

ssh -o BatchMode=yes "$remote" bash -s -- "$release_dir" <<'REMOTE'
set -euo pipefail
umask 077
mkdir -p /home/desarrollo/intranet/releases
if ! mkdir -- "$1"; then
    printf 'No se pudo reservar la carpeta de entrega. Usa una versión nueva si ya existe.\n' >&2
    exit 1
fi
REMOTE

scp -o BatchMode=yes "$archive" "$work_dir/newsolicitudes.sha256" \
    "$work_dir/manifest.json" "$script_dir/release_runtime.py" "$remote:$release_dir/"

ssh -o BatchMode=yes "$remote" bash -s -- "$release_dir" <<'REMOTE'
set -euo pipefail
umask 077
cd -- "$1"
sha256sum -c newsolicitudes.sha256
docker load --input newsolicitudes.tar
python3 release_runtime.py prepare
python3 release_runtime.py deploy
REMOTE

printf 'Entrega %s activa y saludable. Runtime en %s:%s\n' "$release" "$remote" "$release_dir"
