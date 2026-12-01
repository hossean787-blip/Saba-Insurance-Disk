# Saba-Insurance-Disk — سورا

اپلیکیشن اندروید آفلاین برای تهیهٔ لیست دیسک بیمهٔ تأمین اجتماعی، محاسبهٔ حق بیمه،
کنترل پیش از ارسال، پشتیبان‌گیری و آرشیو بستهٔ ارسال.

## ساخت و آزمون

```bash
gradle --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

## مستندات

- [معماری](docs/architecture.md)
- [مهاجرت داده‌ها و بازگشت](docs/migration.md)
- [ساختار فایل‌های DBF](docs/dbf-structure.md)
- [تغییرات](docs/changelog.md)

## تطبیق با فایل پذیرفته‌شدهٔ شعبه

```bash
python3 scripts/dbf_acceptance.py --official ./branch-accepted --generated ./Sura
```

هر دو پوشه باید `DSKKAR00.DBF` و `DSKWOR00.DBF` داشته باشند. ابزار فقط می‌خواند و در
صورت اختلاف با کد خروج ۱ پایان می‌یابد.
