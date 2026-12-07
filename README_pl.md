**Polski** · [English](README.md) · [简体中文](README_zh.md)

> Feature details and integration docs are maintained in the [English README](README.md).

<div align="center">

<img src="assets/kanarek.svg" alt="Kanarek" width="96">

# Kanarek

**Czytnik i widżet wiadomości oraz odtwarzacz radia/IPTV dla Androida.**

[![android CI](https://img.shields.io/github/actions/workflow/status/travnie/kanarek/android-ci.yml?label=android%20CI&logo=android&logoColor=white&style=flat-square)](https://github.com/travnie/kanarek/actions/workflows/android-ci.yml)
[![worker CI](https://img.shields.io/github/actions/workflow/status/travnie/kanarek/worker-ci.yml?label=worker%20CI&logo=cloudflare&logoColor=white&style=flat-square)](https://github.com/travnie/kanarek/actions/workflows/worker-ci.yml)
[![last commit](https://img.shields.io/github/last-commit/travnie/kanarek?color=FFC107&logo=git&logoColor=111&style=flat-square)](https://github.com/travnie/kanarek/commits/main)
[![license](https://img.shields.io/github/license/travnie/kanarek?color=FFC107&logo=opensourceinitiative&logoColor=white&style=flat-square)](https://spdx.org/licenses/MIT)<br>
[![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/) [![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=flat-square&logo=typescript&logoColor=white)](https://www.typescriptlang.org/) ![Gradle](https://img.shields.io/badge/Gradle-02303A?logo=gradle&logoColor=fff&style=flat-square) [![Cloudflare Worker](https://img.shields.io/badge/Worker-F38020?style=flat-square&logo=cloudflareworkers&logoColor=white)](https://developers.cloudflare.com/workers/)<br>
![CodeRabbit Pull Request Reviews](https://img.shields.io/coderabbit/prs/github/travnie/Kanarek?utm_source=oss&utm_medium=github&utm_campaign=travnie%2FKanarek&labelColor=171717&color=FF570A&link=https%3A%2F%2Fcoderabbit.ai&label=CodeRabbit) <a href="https://app.codacy.com/gh/travnie/Kanarek/dashboard?utm_source=gh&utm_medium=referral&utm_content=&utm_campaign=Badge_grade"><img alt="Codacy grade" src="https://app.codacy.com/project/badge/Grade/32aa79f901a14045af03f40a17cf4466"/></a> <a href="https://app.deepsource.com/gh/travnie/Kanarek/" target="_blank"><img alt="DeepSource" title="DeepSource" src="https://app.deepsource.com/gh/travnie/Kanarek.svg/?label=active+issues&show_trend=false&token=8KVyvyxKXZg5RWk7YMq4BDdk"/></a>  
<a href="https://deepwiki.com/travnie/Kanarek"><img src="https://img.shields.io/badge/travnie-%2FKanarek-blue.svg?logo=data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACwAAAAyCAYAAAAnWDnqAAAAAXNSR0IArs4c6QAAA05JREFUaEPtmUtyEzEQhtWTQyQLHNak2AB7ZnyXZMEjXMGeK/AIi+QuHrMnbChYY7MIh8g01fJoopFb0uhhEqqcbWTp06/uv1saEDv4O3n3dV60RfP947Mm9/SQc0ICFQgzfc4CYZoTPAswgSJCCUJUnAAoRHOAUOcATwbmVLWdGoH//PB8mnKqScAhsD0kYP3j/Yt5LPQe2KvcXmGvRHcDnpxfL2zOYJ1mFwrryWTz0advv1Ut4CJgf5uhDuDj5eUcAUoahrdY/56ebRWeraTjMt/00Sh3UDtjgHtQNHwcRGOC98BJEAEymycmYcWwOprTgcB6VZ5JK5TAJ+fXGLBm3FDAmn6oPPjR4rKCAoJCal2eAiQp2x0vxTPB3ALO2CRkwmDy5WohzBDwSEFKRwPbknEggCPB/imwrycgxX2NzoMCHhPkDwqYMr9tRcP5qNrMZHkVnOjRMWwLCcr8ohBVb1OMjxLwGCvjTikrsBOiA6fNyCrm8V1rP93iVPpwaE+gO0SsWmPiXB+jikdf6SizrT5qKasx5j8ABbHpFTx+vFXp9EnYQmLx02h1QTTrl6eDqxLnGjporxl3NL3agEvXdT0WmEost648sQOYAeJS9Q7bfUVoMGnjo4AZdUMQku50McDcMWcBPvr0SzbTAFDfvJqwLzgxwATnCgnp4wDl6Aa+Ax283gghmj+vj7feE2KBBRMW3FzOpLOADl0Isb5587h/U4gGvkt5v60Z1VLG8BhYjbzRwyQZemwAd6cCR5/XFWLYZRIMpX39AR0tjaGGiGzLVyhse5C9RKC6ai42ppWPKiBagOvaYk8lO7DajerabOZP46Lby5wKjw1HCRx7p9sVMOWGzb/vA1hwiWc6jm3MvQDTogQkiqIhJV0nBQBTU+3okKCFDy9WwferkHjtxib7t3xIUQtHxnIwtx4mpg26/HfwVNVDb4oI9RHmx5WGelRVlrtiw43zboCLaxv46AZeB3IlTkwouebTr1y2NjSpHz68WNFjHvupy3q8TFn3Hos2IAk4Ju5dCo8B3wP7VPr/FGaKiG+T+v+TQqIrOqMTL1VdWV1DdmcbO8KXBz6esmYWYKPwDL5b5FA1a0hwapHiom0r/cKaoqr+27/XcrS5UwSMbQAAAABJRU5ErkJggg==" alt="DeepWiki"></a> <a href="https://doi.org/10.5281/zenodo.22022840"><img src="https://zenodo.org/badge/DOI/10.5281/zenodo.22022840.svg" alt="DOI"></a>

</div>

Kanarek łączy trzy narzędzia w jednej natywnej aplikacji:

- **Wiadomości:** czytnik RSS/Atom, artykuły offline, powiadomienia i widżet z pokazem slajdów.
- **Radio i TV:** odtwarzanie w tle, playlisty, Cast i widżet odtwarzacza.
- **Narzędzia:** Codebench, Docbench i Streambench do kodów QR, dokumentów i playlist; kompilacje APK z CI zawierają wersje offline.

Opcjonalny Cloudflare Worker przyspiesza pobieranie i dodaje funkcje sieciowe. Nie jest wymagany: zwykłe kanały RSS/Atom mogą być przetwarzane bezpośrednio na urządzeniu.

## Najważniejsze funkcje

### Wiadomości

- skalowalny widżet z pokazem slajdów, ręczną nawigacją i osobnymi ustawieniami każdego egzemplarza,
- własne źródła RSS 2.0 i Atom, import oraz eksport OPML,
- wyszukiwanie wiadomości, filtrowanie źródeł i tryb najważniejszych nagłówków,
- oznaczanie jako przeczytane, zapisywanie artykułów oraz opcjonalny tekst offline,
- podgląd czystej treści artykułu przy skonfigurowanym Workerze,
- opcjonalne powiadomienia o nowych wiadomościach z godzinami ciszy,
- zachowanie ostatnich poprawnych wiadomości, gdy pojedyncze źródło chwilowo nie działa.

### Dane czytnika i odzyskiwanie

- ekran pamięci z rozmiarem cache feedów i obrazów oraz ręcznym czyszczeniem,
- historia przeczytanych, ukrytych i zapisanych artykułów z opcjonalną treścią offline,
- przenośna kopia i przywracanie ustawień, feedów, stacji i zapisanych artykułów (bez historii przeczytanych i ukrytych).

### Radio i IPTV

- odtwarzanie w tle przez Media3/ExoPlayer z kontrolkami systemowymi,
- import, eksport i edycja playlist M3U/M3U8,
- radio, telewizja, grupy kanałów, ulubione stacje i metadane aktualnego utworu,
- wyszukiwanie stacji w katalogu Radio Browser,
- uzupełnianie brakujących logotypów kanałów przez iptv-org i favikony,
- obsługa `User-Agent` oraz `Referer` zapisanych w playliście,
- Google Cast w wariancie `play`; wariant `foss` nie wymaga usług Google.

### Narzędzia i Benche

- **Codebench:** tworzenie i skanowanie QR/kodów kreskowych, kafelek szybkich ustawień i potwierdzenie przed akcjami zewnętrznymi.
- **Docbench:** edycja, konwersja i eksport obsługiwanych dokumentów i tekstów.
- **Streambench:** analiza playlist, XMLTV i diagnostyka streamów bez zastępowania odtwarzacza ani bazy stacji Kanarka.
- Trzy przypięte przenośne buildy w APK z CI (release/preview), izolowane pochodzenie WebView i opcjonalny tryb hostowany.
- Otwieranie plików przez systemowe Otwórz za pomocą/Udostępnij i, w trybie wbudowanym, eksport przez selektor dokumentów. Import ograniczony, tylko do odczytu; oryginał bez zmian.

Offline dotyczy narzędzi w APK, nie zdalnych streamów, dostawców online ani trybu hostowanego. [Integracja narzędzi](docs/TOOLS_INTEGRATION.md).

## Instalacja

[![Pobierz APK](https://img.shields.io/badge/Pobierz%20APK-238636?style=for-the-badge&logo=android&logoColor=white)](https://github.com/travnie/kanarek/releases)

- `play`: zawiera obsługę Google Cast,
- `foss`: wariant bez GMS, przeznaczony dla środowisk FOSS i F-Droid.

Minimalna wersja systemu to Android 8.0 (API 26).

## Szybki start

1. Zainstaluj wybrany wariant APK.
2. Otwórz Kanarka i wybierz **Wiadomości**, **Radio i TV** albo **Narzędzia**.
3. Dodaj własne źródła RSS/Atom lub zaimportuj OPML.
4. Dodaj stacje ręcznie, wyszukaj radio albo zaimportuj playlistę M3U/M3U8.
5. Otwórz Narzędzia lub udostępnij plik do Kanarka; dodaj kafelek skanowania QR do szybkich ustawień.
6. Przytrzymaj ekran główny Androida, otwórz **Widżety** i dodaj wybrany widżet Kanarka.

Pole Backend URL może pozostać puste: zwykłe feedy są wtedy odświeżane na urządzeniu, a odkrywanie źródeł, wyszukiwanie stacji i dobieranie logo mogą korzystać z wbudowanego domyślnego serwisu Kanarka. Własny adres Workera ustaw dopiero wtedy, gdy chcesz kierować przez niego normalne odświeżanie feedów albo używać funkcji zależnych od świadomej konfiguracji operatora, takich jak czysty czytnik i synchronizacja stanu.

Adres Backend URL może pozostać pusty: zwykłe odświeżanie feedów odbywa się na urządzeniu, a wykrywanie źródeł, wyszukiwanie stacji i pobieranie logotypów może korzystać z wbudowanej domyślnej usługi Kanarka. Własny adres Workera ustaw tylko wtedy, gdy chcesz kierować przez niego zwykłe odświeżanie feedów lub korzystać z funkcji kontrolowanych przez operatora, np. ekstrakcji czystej treści i synchronizacji stanu.

## Dokumentacja

- [Narzędzia, Benche i udostępnianie plików](docs/TOOLS_INTEGRATION.md)
- [Architektura](docs/ARCHITECTURE.md)
- [Budowanie, testy i CI](docs/DEVELOPMENT.md)
- [Cloudflare Worker i API](docs/WORKER.md)
- [Historia projektu](docs/HISTORY.md)
- [Notatki do zgłoszenia w F-Droidzie](docs/FDROID.md)

Kanarek powstawał w repozytorium [trvny/feeds](https://github.com/trvny/feeds) do sierpnia 2026 i
został stamtąd wydzielony razem z całą historią.

## Rozwój

Skrypty Gradle wrappera celowo nie są commitowane. Na świeżym klonie zainstaluj dokładną wersję Gradle wskazaną w `gradle/wrapper/gradle-wrapper.properties`, a następnie utwórz wrapper przed użyciem `./gradlew`:

```bash
GRADLE_VERSION=$(sed -n 's#^distributionUrl=.*/gradle-\([0-9][A-Za-z0-9.-]*\)-\(bin\|all\)\.zip$#\1#p' gradle/wrapper/gradle-wrapper.properties)
command -v gradle >/dev/null || { echo "Najpierw zainstaluj Gradle $GRADLE_VERSION" >&2; exit 1; }
gradle --version | grep -F "Gradle $GRADLE_VERSION" >/dev/null || { echo "Do utworzenia wrappera użyj Gradle $GRADLE_VERSION" >&2; exit 1; }
gradle wrapper --gradle-version "$GRADLE_VERSION" --no-daemon
./gradlew assembleDebug
./gradlew testPlayDebugUnitTest
```

Lokalny APK z offline Benches: Node 24 z npm, git, Bash 4+ i `sha256sum`. Przygotuj przypięte zasoby przed kompilacją:

```bash
bash .github/scripts/stage-benches.sh && ./gradlew assembleDebug
```

## [Licencja](LICENSE)

[![License](https://www.shieldcn.dev/github/license/travnie/kanarek.svg?variant=branded&size=xm&mode=light&theme=neutral&font=jetbrains-mono)](https://spdx.org/licenses/MIT)

---
## 💬 Cytat z szuflady
<!-- markdownlint-disable MD033 -->
<!--STARTS_HERE_QUOTE_README-->
<i>❝When a wise man is advised of his errors, he will reflect on and improve his conduct. When his misconduct is pointed out, a foolish man will not only disregard the advice but rather repeat the same error. — Buddha❞</i>
<!--ENDS_HERE_QUOTE_README-->
<!-- markdownlint-enable MD033 -->

