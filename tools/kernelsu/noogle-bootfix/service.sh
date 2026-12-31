#!/system/bin/sh
MODDIR=${0%/*}
while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done
sh "$MODDIR/boot-completed.sh"

# Stock GMS can rewrite the shared GServices cache after the late microG swap.
# Keep checking only the SQLite header; run the archival repair only on v4.
DB=/data/user/0/com.google.android.gms/databases/gservices.db
EXPECTED=/product/priv-app/GmsCoreMG/GmsCoreMG.apk
while true; do
  case "$(pm path com.google.android.gms 2>/dev/null)" in
    *"$EXPECTED"*)
      VERSION=$(od -An -tu1 -j60 -N4 "$DB" 2>/dev/null | tr -s ' ' | sed 's/^ //;s/ $//')
      [ "$VERSION" = '0 0 0 4' ] && sh "$MODDIR/repair-gservices.sh"
      ;;
  esac
  sleep 3
done
