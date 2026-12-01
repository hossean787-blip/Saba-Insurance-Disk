#!/usr/bin/env bash
# Real in-place upgrade smoke test.
#
# Installs an older SURA build, writes a small but complete v11-era data set into
# its private database, then installs the new build over it (same signing key) and
# proves that the database moved to v12 with every row still present.
#
# Requires a booted emulator/device with adb, both APKs signed by the same key, and
# python3 on the host. This script is run by .github/workflows/sura-upgrade-smoke.yml.
set -euo pipefail

PACKAGE="${PACKAGE:-ir.saba.insurancedisk}"
LEGACY_APK="${LEGACY_APK:?path to the old APK is required}"
NEW_APK="${NEW_APK:?path to the new APK is required}"
OUT="${OUT:-ui-artifacts/upgrade}"
mkdir -p "$OUT"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

fail() { echo "FAIL: $*" >&2; exit 1; }
note() { echo "== $*"; }

adb wait-for-device
for _ in $(seq 1 60); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
  sleep 2
done
adb shell input keyevent KEYCODE_WAKEUP || true

install_apk() {
  local apk="$1" label="$2"
  [ -s "$apk" ] || fail "$label APK is missing: $apk"
  for attempt in 1 2 3; do
    if adb install --no-streaming -r "$apk"; then
      note "$label installed"
      return 0
    fi
    echo "$label install attempt $attempt failed; retrying" >&2
    sleep 8
  done
  fail "$label could not be installed"
}

launch_app() {
  adb shell am force-stop "$PACKAGE" || true
  adb shell monkey -p "$PACKAGE" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
  sleep 12
  adb shell pidof "$PACKAGE" >/dev/null || fail "app process did not start"
}

pull_database() {
  local target="$1"
  adb shell am force-stop "$PACKAGE" || true
  sleep 3
  # Confirm the app actually created a readable SQLite file before pulling it.
  local remote_info
  remote_info=$(adb shell run-as "$PACKAGE" sh -c 'ls -ln databases/insurance.db 2>&1; file databases/insurance.db 2>&1' | tr -d '\r' || true)
  echo "$remote_info"
  echo "$remote_info" | grep -q 'insurance.db' || fail "private database is missing; app may not have opened its database"
  adb exec-out run-as "$PACKAGE" sh -c 'cat databases/insurance.db' > "$target"
  [ -s "$target" ] || fail "could not read the private database"
  if ! head -c 16 "$target" | grep -aq 'SQLite format 3'; then
    echo "Pulled database is not SQLite; first bytes:" >&2
    head -c 240 "$target" | od -An -tx1c >&2
    fail "private database pull returned non-SQLite content"
  fi
  # SQLite may keep committed pages in WAL after the app is force-stopped.
  # Pull the sidecar too, then let host SQLite checkpoint it into the main file.
  local wal_size
  wal_size=$(adb shell run-as "$PACKAGE" stat -c %s databases/insurance.db-wal 2>/dev/null | tr -d '\r' || true)
  if [ -n "$wal_size" ] && [ "$wal_size" != "0" ]; then
    adb exec-out run-as "$PACKAGE" sh -c 'cat databases/insurance.db-wal' > "${target}-wal"
    local shm_size
    shm_size=$(adb shell run-as "$PACKAGE" stat -c %s databases/insurance.db-shm 2>/dev/null | tr -d '\r' || true)
    if [ -n "$shm_size" ] && [ "$shm_size" != "0" ]; then
      adb exec-out run-as "$PACKAGE" sh -c 'cat databases/insurance.db-shm' > "${target}-shm"
    fi
    python3 - "$target" <<'PY'
import sqlite3, sys
db = sqlite3.connect(sys.argv[1])
result = db.execute("PRAGMA wal_checkpoint(TRUNCATE)").fetchone()
if result and result[0] != 0:
    raise SystemExit(f"WAL checkpoint remained busy: {result}")
integrity = db.execute("PRAGMA integrity_check").fetchone()[0]
if integrity != "ok":
    raise SystemExit(f"SQLite integrity check failed: {integrity}")
db.close()
PY
    rm -f "${target}-wal" "${target}-shm"
  fi
}

push_database() {
  local source="$1"
  adb push "$source" /data/local/tmp/sura-upgrade.db >/dev/null
  adb shell run-as "$PACKAGE" cp /data/local/tmp/sura-upgrade.db databases/insurance.db
  adb shell run-as "$PACKAGE" rm -f databases/insurance.db-wal databases/insurance.db-shm databases/insurance.db-journal
  adb shell run-as "$PACKAGE" chmod 600 databases/insurance.db
  adb shell rm -f /data/local/tmp/sura-upgrade.db
}

# --- 1. legacy install and first launch (creates the old schema) ---------------
install_apk "$LEGACY_APK" "legacy APK"
adb shell pm clear "$PACKAGE" >/dev/null || true
launch_app
pull_database "$WORK/legacy.db"

LEGACY_VERSION=$(python3 - "$WORK/legacy.db" <<'PY'
import sqlite3, sys
db = sqlite3.connect(sys.argv[1])
print(db.execute("PRAGMA user_version").fetchone()[0])
db.close()
PY
)
note "legacy database version: $LEGACY_VERSION"
[ "$LEGACY_VERSION" -lt 12 ] || fail "legacy build already uses schema $LEGACY_VERSION; the test is meaningless"

# --- 2. seed data that must survive the upgrade -------------------------------
python3 - "$WORK/legacy.db" <<'PY'
import sqlite3, sys
db = sqlite3.connect(sys.argv[1])
cur = db.cursor()
cur.execute(
    "INSERT INTO workshops(name,code,employer,address,insurance_rate) VALUES(?,?,?,?,?)",
    ("کارگاه آزمون ارتقا", "1234567", "شرکت آزمون", "تهران", 23.0),
)
workshop = cur.lastrowid
cur.execute(
    "INSERT INTO employees(workshop_id,name,national_id,insurance_no,first_name,last_name,gender,job_title,job_code) "
    "VALUES(?,?,?,?,?,?,?,?,?)",
    (workshop, "زهرا محمدی", "0499370899", "0001234567", "زهرا", "محمدی", "زن", "کارشناس", "123456"),
)
employee = cur.lastrowid
cur.execute(
    "INSERT INTO insurance_lists(workshop_id,year,month,list_number,contract_row) VALUES(?,?,?,?,?)",
    (workshop, 1404, 5, 1, "12"),
)
list_id = cur.lastrowid
cur.execute(
    "INSERT INTO insurance_list_items(list_id,employee_id,days,daily_wage,benefits) VALUES(?,?,?,?,?)",
    (list_id, employee, 30, 5541850, 1000000),
)
db.commit()
cur.execute("PRAGMA wal_checkpoint(TRUNCATE)")
print(f"seeded workshop={workshop} employee={employee} list={list_id}")
db.close()
PY
push_database "$WORK/legacy.db"
note "legacy database seeded"

# --- 3. install the new build over the legacy one -----------------------------
install_apk "$NEW_APK" "new APK"
launch_app
pull_database "$WORK/upgraded.db"
cp "$WORK/upgraded.db" "$OUT/upgraded.db"

# --- 4. assert schema, data and migration evidence ----------------------------
python3 - "$WORK/upgraded.db" "$OUT/upgrade-report.json" "$LEGACY_VERSION" <<'PY'
import json, sqlite3, sys
db = sqlite3.connect(sys.argv[1])
cur = db.cursor()
version = cur.execute("PRAGMA user_version").fetchone()[0]
tables = {r[0] for r in cur.execute("SELECT name FROM sqlite_master WHERE type='table'")}
required = {"employers", "wage_rules", "audit_log", "submissions",
            "employee_transfers", "app_settings", "schema_migrations"}
missing = sorted(required - tables)
counts = {t: cur.execute(f"SELECT COUNT(*) FROM {t}").fetchone()[0]
          for t in ("workshops", "employees", "insurance_lists", "insurance_list_items")}
ledger = cur.execute("SELECT MAX(version) FROM schema_migrations").fetchone()[0]
employer_id = cur.execute("SELECT employer_id FROM workshops WHERE code='1234567'").fetchone()[0]
employer = cur.execute("SELECT name FROM employers WHERE id=?", (employer_id,)).fetchone()
rules = {r[0] for r in cur.execute("SELECT year FROM wage_rules")}
report = {
    "legacyVersion": int(sys.argv[3]),
    "upgradedVersion": version,
    "tables": sorted(tables & required),
    "missingTables": missing,
    "counts": counts,
    "ledgerVersion": ledger,
    "employer": employer[0] if employer else None,
    "wageRuleYears": sorted(rules),
}
json.dump(report, open(sys.argv[2], "w", encoding="utf-8"), ensure_ascii=False, indent=2)
print(json.dumps(report, ensure_ascii=False, indent=2))
errors = []
if version != 12:
    errors.append(f"schema version is {version}, expected 12")
if ledger != 12:
    errors.append(f"migration ledger max is {ledger}, expected 12")
if missing:
    errors.append(f"missing v12 tables: {missing}")
if counts != {"workshops": 1, "employees": 1, "insurance_lists": 1, "insurance_list_items": 1}:
    errors.append(f"row counts changed: {counts}")
if not employer or employer[0] != "شرکت آزمون":
    errors.append("legacy employer text was not linked to employers")
if not {1404, 1405}.issubset(rules):
    errors.append(f"wage rules missing: {rules}")
db.close()
if errors:
    print("\n".join("FAIL: " + e for e in errors), file=sys.stderr)
    sys.exit(1)
PY

# The new APK must also leave a pre-migration file copy behind.
adb shell run-as "$PACKAGE" ls files/migration-backups > "$OUT/migration-backups.txt" 2>&1 || true
grep -q "insurance.db" "$OUT/migration-backups.txt" || fail "no pre-migration backup was kept"
adb exec-out screencap -p > "$OUT/after-upgrade.png" || true
adb shell dumpsys package "$PACKAGE" > "$OUT/package.txt" || true

note "upgrade smoke passed: schema $LEGACY_VERSION -> 12 with all rows preserved"
