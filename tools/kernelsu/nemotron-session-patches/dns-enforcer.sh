#!/system/bin/sh
# Root-owned source of truth for the device's Private DNS configuration.
set -eu

expected_mode=hostname
expected_hostname=b1ed39.dns.nextdns.io
current_mode=$(settings get global private_dns_mode 2>/dev/null || true)
current_hostname=$(settings get global private_dns_specifier 2>/dev/null || true)

if [ "$current_mode" != "$expected_mode" ] || [ "$current_hostname" != "$expected_hostname" ]; then
  # Set the hostname first so hostname mode never briefly points at an empty value.
  settings put global private_dns_specifier "$expected_hostname"
  settings put global private_dns_mode "$expected_mode"
fi

actual_mode=$(settings get global private_dns_mode 2>/dev/null || true)
actual_hostname=$(settings get global private_dns_specifier 2>/dev/null || true)
[ "$actual_mode" = "$expected_mode" ] && [ "$actual_hostname" = "$expected_hostname" ] || {
  echo "verification_failed mode=$actual_mode hostname=$actual_hostname"
  exit 1
}
echo "private_dns_locked mode=$actual_mode hostname=$actual_hostname"
