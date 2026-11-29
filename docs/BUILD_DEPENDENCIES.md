# تراخيص واعتماديات البناء

| المكوّن المباشر | النسخة | الترخيص المسجل |
|---|---|---|
| Gradle Wrapper وGradle | 8.9 | Apache-2.0 |
| Android Gradle Plugin | 8.7.3 | Apache-2.0 لمصدر Android Build Tools |
| JUnit | 4.13.2 | EPL-1.0 |
| AndroidX Test Core | 1.6.1 | Apache-2.0 |
| AndroidX Test Runner | 1.6.2 | Apache-2.0 |
| AndroidX Test Ext JUnit | 1.2.1 | Apache-2.0 |
| Fluent Emoji | الالتزام المثبت في سجل الأصول | MIT |

ينتج `./gradlew :app:generateDebugSbom` ملف CycloneDX 1.5 في `app/build/reports/sbom/alquds-debug.cdx.json` من الاعتماديات المباشرة والمتعدية المحلولة للتطبيق والاختبارات. يميز الملف نطاق التطبيق من نطاق الاختبارات. تربط CI الجرد بحزمة Debug وبصمة APK. تراجع تراخيص الاعتماديات المتعدية ومواد المصادر في سجل الإصدار عند اعتماد التوزيع.

- [Gradle](https://github.com/gradle/gradle/blob/v8.9.0/LICENSE)
- [Android Build Tools](https://android.googlesource.com/platform/tools/base/+/refs/heads/mirror-goog-studio-main/NOTICE)
- [JUnit 4](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt)
- [AndroidX Test](https://github.com/android/android-test/blob/main/LICENSE)
- [Fluent Emoji](../third_party/fluent-emoji/LICENSE)

يُلزم [ملف التحقق](../gradle/verification-metadata.xml) Gradle ببصمات SHA‑256 للمكونات وبياناتها الوصفية. وُلّد الملف من مستودعات البناء المعرّفة ثم طوبقت ملفات الاعتماديات الخمسة المباشرة مع الملفات المنشورة في Google Maven وMaven Central. يتضمن الملف حزم AAPT2 الخاصة بـLinux وmacOS وWindows. نفّذنا بوابة البناء على Linux.
