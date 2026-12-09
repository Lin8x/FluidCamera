# Translating FluidCamera

FluidCamera ships in English for now, but every piece of text in the app is ready to be
translated. Translations are very welcome.

## Adding a language

1. Copy `app/src/main/res/values/strings.xml` to `app/src/main/res/values-<lang>/strings.xml`,
   using the [language code](https://developer.android.com/guide/topics/resources/providing-resources#AlternativeResources):
   `values-de` for German, `values-pt-rBR` for Brazilian Portuguese, `values-b+sr+Latn` for
   Serbian in Latin script, and so on.
2. Translate the text between the tags. Keep:
   - the `name="..."` attributes exactly as they are
   - placeholders like `%1$s` and `%1$d` (you may move them within the sentence)
   - escaped characters like `\'` and `\"`
   - `<plurals>` entries: add the forms your language needs (`zero`, `one`, `two`, `few`, `many`, `other`)
3. Leave out any string marked `translatable="false"`.
4. When the translation is complete, add the language to `app/src/main/res/xml/locales_config.xml`:

   ```xml
   <locale android:name="de" />
   ```

   This makes it show up in Android 13+'s per-app language setting (Settings › Apps › FluidCamera › Language).
5. Add the language code to `localeFilters` in `app/build.gradle.kts`:

   ```kotlin
   androidResources { localeFilters += listOf("en", "de") }
   ```

   Release builds only keep the languages listed there.
6. Optional: translate the store texts in `fastlane/metadata/android/en-US/` into
   `fastlane/metadata/android/<lang>/` (F-Droid shows them).

Then send it as a pull request or attach the file to an issue.

## Tips

- Keep it short: buttons and mode names sit in small spaces on the camera screen.
- Use the words your phone's own camera app uses in your language for things like "Portrait",
  "Night", "Timer" and "Aspect ratio".
- Check it on a phone: `./scripts/dev.sh`, then pick the language for FluidCamera in Android settings.
