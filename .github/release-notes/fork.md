نسخه فورک غیررسمی بر پایه **BitChord {{VERSION}}**

## قابلیت‌های اضافه‌شده در این فورک

- کتابخانه آفلاین و حالت آفلاین
- ذخیره لیریکس و ترجمه دانلودها برای پخش آفلاین
- ترجمه لیریکس با اولویت Gemini و fallback به گوگل
- دانلود مستقیم فایل اصلی همراه با sidecarهای لیریکس
- خروجی MP3 تگ‌دار با LAME و اطلاعات منبع/ترجمه، در مسیر `Music/BitChord`

## فایل‌های دانلود

| فایل | مناسب برای |
| --- | --- |
| `BitChord-{{TAG}}_arm64-v8a.apk` | گوشی‌های ۶۴بیتی (اکثر دستگاه‌های جدید) |
| `BitChord-{{TAG}}_armeabi-v7a.apk` | گوشی‌های ۳۲بیتی قدیمی‌تر |

## SHA-256

```text
{{SHA256_ARM64}}  BitChord-{{TAG}}_arm64-v8a.apk
{{SHA256_ARMV7}}  BitChord-{{TAG}}_armeabi-v7a.apk
```

## نصب و به‌روزرسانی

- اگر نسخه رسمی BitChord نصب است، به‌دلیل تفاوت امضا ابتدا باید آن را حذف کنید.
- نسخه‌های بعدی همین فورک روی هم به‌روزرسانی می‌شوند.

## سورس، اعتبار و لایسنس

- سورس دقیق این نسخه: https://github.com/mehdichamani/BitChord/tree/{{TAG}}
- سازنده اصلی: **Kushagra Singh** — https://github.com/kushagrasinghx/BitChord
- لایسنس: **GPLv3** (کتابخانه LAME تحت **LGPL-2.0-or-later**؛ جزئیات در `licenses/` و `native/third_party/README.md`)
- این نسخه غیررسمی است و وابسته یا تأییدشده از سوی سازنده اصلی، YouTube یا Google نیست.
