#!/usr/bin/env bash
set -euo pipefail

[[ $(hostname -s) == server-app ]]

padre=/opt/qa-replica/feriados-storage
destino=$padre/documentos
punto_smb=/mnt/permisos-fac
recurso=//192.168.10.77/Permisos_FAC
origen=$punto_smb/app-feriados/server-app/documentos

case "${1:-}" in
    preparar)
        install -d -m 0700 /opt/qa-replica/feriados-cola
        if ! mountpoint -q "$padre"; then
            install -d -m 0755 "$destino"
            mount --bind "$padre" "$padre"
            mount --make-rprivate "$padre"
        fi
        mount -o remount,bind,ro "$padre"
        mount --make-rshared "$padre"
        ;;
    conectar)
        mountpoint -q "$padre"
        if mountpoint -q "$destino"; then
            findmnt -rn -M "$destino" -o FSTYPE | grep -Fxq cifs
            exit
        fi
        if ! findmnt -rn -M "$punto_smb" -o SOURCE,FSTYPE | grep -Fxq "$recurso cifs"; then
            mount "$punto_smb"
        fi
        findmnt -rn -M "$punto_smb" -o SOURCE,FSTYPE | grep -Fxq "$recurso cifs"
        test -d "$origen"
        mount --bind "$origen" "$destino"
        ;;
    *) exit 2 ;;
esac
