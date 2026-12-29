<div align="center">

<img src="ForkBanner.png" alt="اسکرین‌شات‌های قابلیت‌های این فورک: کلید Gemini، ترجمه لیریکس، کتابخانه آفلاین Saved MP3 ++ و فایل‌های Music/BitChord" width="100%" />

</div>

# BitChord (فورک شخصی)

این مخزن یک **فورک غیررسمی و شخصی** از [BitChord](https://github.com/kushagrasinghx/BitChord) است که برای افزودن چند قابلیت جدید نگهداری می‌شود.

## دانلود

- **[دانلود آخرین نسخه](https://github.com/mehdichamani/BitChord/releases/latest)**
- [مشاهده همه نسخه‌ها](https://github.com/mehdichamani/BitChord/releases)

| فایل | مناسب برای |
| --- | --- |
| `BitChord-<version>-fork_arm64-v8a.apk` | گوشی‌های ۶۴بیتی (اکثر دستگاه‌های جدید اندروید) |
| `BitChord-<version>-fork_armeabi-v7a.apk` | گوشی‌های ۳۲بیتی قدیمی‌تر |

## قابلیت‌های اضافه‌شده در این فورک

- **کتابخانه آفلاین و حالت آفلاین** ([مستندات](docs/OFFLINE_LIBRARY.md))
- **ذخیره لیریکس و ترجمه دانلودها** برای پخش آفلاین
- **ترجمه لیریکس با اولویت Gemini** و fallback به گوگل ([مستندات](docs/LYRICS_TRANSLATION.md))
- **دانلود مستقیم فایل اصلی** همراه با sidecarهای لیریکس
- **خروجی MP3 تگ‌دار با LAME** همراه با اطلاعات منبع/ترجمه، ذخیره‌شده در `Music/BitChord` («Save MP3 ++» برای یک آهنگ)
- **ذخیره دسته‌ای پلی‌لیست/آلبوم** با «Save All as MP3 ++» برای ساخت MP3 تگ‌دار همراه لیریکس و ترجمه برای همه آهنگ‌ها

## نصب و به‌روزرسانی

1. فایل مناسب معماری گوشی خود را از صفحه [Releases](https://github.com/mehdichamani/BitChord/releases/latest) دانلود و نصب کنید.
2. **نکته مهم درباره امضا:** چون امضای این فورک با نسخه رسمی متفاوت است، اگر نسخه رسمی BitChord روی گوشی نصب باشد، ابتدا باید آن را حذف کنید. نسخه‌های بعدی همین فورک مستقیماً روی هم آپدیت می‌شوند.
3. آپدیت‌کننده درون‌برنامه‌ای این فورک فقط ریلیزهای `mehdichamani/BitChord` را بررسی می‌کند.

## اعتبار و لایسنس

- سازنده اصلی: **Kushagra Singh** — مخزن اصلی: [github.com/kushagrasinghx/BitChord](https://github.com/kushagrasinghx/BitChord)
- این فورک غیررسمی است و وابسته یا تأییدشده از سوی سازنده اصلی، YouTube یا Google نیست.
- لایسنس پروژه: **GPLv3** — متن کامل در [LICENSE](LICENSE).
- کتابخانه‌های شخص ثالث (از جمله LAME با لایسنس LGPL-2.0-or-later، Oboe، libusb و Signalsmith) در [native/third_party/README.md](native/third_party/README.md) و پوشه `licenses/` مستند شده‌اند.
