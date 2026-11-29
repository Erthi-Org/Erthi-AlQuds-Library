# قارئ EPUB المحلي

من «المكتبة» افتح «كتبي وقراءة PDF» ثم «كتب EPUB». اختر كتابًا يمكنك استخدامه من منتقي ملفات Android. يحفظ التطبيق نسخة خاصة ويعرض النص حسب ترتيب القراءة في EPUB 2 أو 3. تقود «أدوات القراءة» إلى الفصول، والبحث، والعلامات، وحجم الخط وتباعده، والمظهر. تحفظ النسخة الحالية الفصل وبداية السطر عند التمرير والعودة إلى الكتاب. حذف النسخة المحلية يزيل علامات هذا الكتاب ويترك الملف الأصلي في موقعه.

يبحث القارئ في نص XHTML القابل لإعادة التدفق داخل الكتاب المستورد. يطبّع العربية وعلامات الترقيم لأغراض المطابقة، ويعرض مقتطفًا من النص الأصلي، وينتقل إلى الفقرة ويميزها. الفهرس يستخدم عناوين EPUB 3 nav وEPUB 2 NCX عند توفرها ثم يعود إلى العنوان داخل الفصل. تستهدف الأجزاء المشار إليها في ملف واحد بداية الفصل. نتائج البحث مرتبة حسب الكتاب ومحدودة بأول 80 فقرة.

تدعم هذه الدفعة النصوص المحلية العربية والإنجليزية، ولا تشمل إخراج الصفحات ثابتة التخطيط أو الصور أو CSS أو الصوت أو DRM أو البحث في PDF المصور. الملاحظات والتظليل الدائم وتسمية العلامات والنسخ والاستعادة بنود مفتوحة.

## Offline EPUB reader

Open **EPUB books** from the personal library, then choose an unprotected book through Android’s file picker. **Reading tools** opens the chapter list, in-book search, bookmarks and display settings. The reader reflows XHTML text, saves the chapter and reading line, and supports light and dark modes. Removing a book deletes its private app copy and bookmarks. The source file stays where it was.

Native Android text rendering supports Arabic and English text and paragraph direction. Search preserves original text in snippets and highlights the matching paragraph. This iteration covers reflowable text. Fixed layouts, pictures, stylesheets, DRM, permanent annotations and local backup are outside the current implementation.

## Technical limits and dependency choice

Application code uses Android XmlPullParser, the platform ZIP APIs and native text views. This avoids adding a JavaScript runtime, network resource loader or third-party EPUB dependency. On API 24 this provides a consistent text-only reading surface. A formatter using WebView would require independent resource isolation and native library options would need Android 7, update and license review.

Limits are 32 MiB per EPUB, 256 MiB for local EPUB copies, 256 books and chapters, 2,048 archive members, 64 MiB declared expanded data, 32 MiB parsed spine resources, 512 KiB per XML document, 120,000 characters per chapter, four million characters per book and 128 bookmarks per book. There is no filesystem extraction. Only selected package, navigation and spine entries are decompressed under independent read bounds. XML internal DTDs and nested depth beyond 64 are rejected. External DTDs are never loaded. Encryption and rights markers lead to rejection. Imports validate before the database insert, deduplicate by SHA-256 and clean staged or unreferenced copies in the private storage directory on the next import.

The automated synthetic fixtures cover EPUB 2 and 3, Arabic and English text, NCX and nav, chapter order, source-file independence, rejection of invalid content and local reading state. See the [accessibility audit](ACCESSIBILITY_AUDIT.md) for manual checks still required.
