# قياسات الأداء | Performance

قيس فتح EPUB وقراءة طبقته النصية والبحث فيه على محاكي GitHub Actions في تنفيذ آلي واحد لكل API. العينة اصطناعية بكتاب من فصلين و4,000 فقرة. يبدأ القياس بعد الاستيراد، ولا يشمل بدء التطبيق أو تحميل الواجهة.

| الالتزام | البيئة | فتح EPUB وفك النص | البحث داخل النص |
|---|---|---:|---:|
| `a1f5532` | Android 7 / API 24 | 15.65 ms | 1,105.16 ms |
| `a1f5532` | Android 15 / API 35 | 112.65 ms | 548.43 ms |
| `fcb5c7d` | Android 7 / API 24 | 10.99 ms | 59.01 ms |
| `fcb5c7d` | Android 15 / API 35 | 51.25 ms | 90.91 ms |

الأرقام من رسائل `AlQudsEpubTiming` ضمن سجل الاختبار. تختلف بيئات المحاكي وحالة التخزين المؤقت. لا يصلح هذا القياس المفرد للمقارنة بين الإصدارات أو لتحديد أداء جهاز فعلي. تبقى قياسات بدء التطبيق والذاكرة والمعالج والملفات المركبة والسلاسة والأجهزة الحقيقية مفتوحة. [API 24](https://github.com/Erthi-Org/Erthi-AlQuds-Library/actions/runs/46239809063/artifacts/15301004078) · [API 35](https://github.com/Erthi-Org/Erthi-AlQuds-Library/actions/runs/46239809063/artifacts/15301926450)

قيس حجم APK التجريبي عند `fcb5c7d` فبلغ 2,517,150 بايت. [الحزمة المقيسة](https://github.com/Erthi-Org/Erthi-AlQuds-Library/actions/runs/46240420302/artifacts/15301204382) · [تقارير القياس API 24](https://github.com/Erthi-Org/Erthi-AlQuds-Library/actions/runs/46240420306/artifacts/15301567573) · [تقارير القياس API 35](https://github.com/Erthi-Org/Erthi-AlQuds-Library/actions/runs/46240420306/artifacts/15301284413)
