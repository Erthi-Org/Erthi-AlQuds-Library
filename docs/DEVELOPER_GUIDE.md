# دليل التطوير والبناء

## البيئة

ثبّت JDK 17 وAndroid SDK Platform 35 وBuild Tools 34.0.0. اضبط `ANDROID_HOME` على موقع SDK، وأضف platform-tools إلى PATH لتشغيل adb. يُشغّل Gradle Wrapper الإصدار 8.9 ببصمة التوزيعة المثبتة في ملف الخصائص. بصمة JAR الرسمية هي `498495120a03b9a6ab5d155f5de3c8f0d986a449153702fb80fc80e134484f17`. [قائمة Gradle للبصمات](https://gradle.org/release-checksums/)

```sh
python3 -m unittest discover -s tests -v
python3 tools/check_source_policy.py
./gradlew --no-daemon testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug generateDebugSbom
./gradlew --no-daemon connectedDebugAndroidTest
python3 tests/run_process_restart.py
```

شغّل الأمرين الأخيرين على محاكي مخصص للاختبارات. مصفوفة CI تستخدم API 24 و35، وتبني مهمة الترقية النسخة التاريخية 1.6.1 والنسخة الحالية بشهادة Debug مشتركة على محاكي جديد. تُحفظ تقارير Gradle في مجلدات `app/build` وحزمة الاختبار في `app/build/outputs/apk/debug`. لقطات CI مرتبطة بتشغيل المحاكي؛ يُسجل مصدر اللقطات المحفوظة في `docs/screenshots`.

[جرد الاعتماديات والتراخيص](BUILD_DEPENDENCIES.md)

## ترحيلات التخزين

يحافظ الفهرس على مخططه واسم حزمته. عند تغيير مخطط قاعدة PDF، اختبر فتح نسخة قاعدة من الإصدار الأقدم واستئناف القراءة بملفاتها. اختبار مخطط SQLite منفصل عن توافق توقيع APK عند الترقية. [ترحيل الفهرس](DATA_MIGRATION.md) · [قارئ PDF](LOCAL_PDF_READER.md)

## إدارة المصادر

سجل المضيف والوجهات وشروط الاستخدام وحقوق كل مادة وأصل في [سجل المحتوى](CONTENT_REGISTRY.json). يبين الرمز `null` غياب توثيق الحق. استخدم استجابات محلية لاختبار صيغ المزود وحدود الموارد والإلغاء قبل الاختبار الشبكي. قرار إتاحة إعادة العرض أو التنزيل يحتاج نص ترخيص يغطي المادة والاستخدام.

## تسليم الإصدار

إلى أن تكتمل [بوابات الإصدار](RELEASE_CHECKLIST.md)، توصف الحزم التجريبية باسمها وتوقيعها والمراجعة التي بُنيت منها. يراجع المالك التوافق على جهاز فعلي وحقوق المواد قبل اعتماد النشر.
