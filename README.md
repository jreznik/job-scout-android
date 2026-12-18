# Hledač práce (JobScout)

Android aplikace, která pravidelně prochází pracovní portály, vyřadí nabídky, které neodpovídají vašim kritériím, a nové shody uloží do přehledného seznamu. Běží celá v telefonu: nemá server, účet, cloud ani sledování. Data (stažené inzeráty, oblíbené, poznámky, nastavení) zůstávají v lokální databázi SQLite.

Projekt vznikl pro konkrétní hledání (administrativa a finance v Brně a Jihomoravském kraji), od verze 0.2 je ale nastavení obecné: každý si může založit vlastní profily hledání s libovolnou lokalitou, oborem a dalšími kritérii.

Aktuální verze: **0.4** (`versionCode = 4`).

## Co aplikace umí (v0.4)

- **Průvodce nastavením** v 8 krocích: *Profil a začátek → Lokalita – kraje a města → Bydliště a dojezd → Home office a kombinace → Obor / typ pozice → Úvazek a jazyk inzerátu → Další kritéria → Shrnutí a uložení*. Při prvním spuštění se otevře sám, později ho lze spustit znovu. Každé dokončení průvodce založí nový profil a existující profily nepřepíše. Na začátku lze vyjít z volitelné šablony (původní nastavení pro Brno, finance na dálku, nebo prázdné hledání).
- **Uložené typy hledání**: více nezávislých profilů, mezi kterými se přepíná na záložce *Nabídky*. Ve *Nastavení* jde profil přepnout, upravit průvodcem, přejmenovat, duplikovat nebo smazat. Úprava filtrů se týká jen aktivního profilu.
- **Filtry s vícenásobným výběrem**:
  - lokalita: všech 14 krajů, libovolná města, nebo celá ČR;
  - bydliště a okruh v km, vybrané na interaktivní mapě (OpenStreetMap přes Leaflet, knihovna je součástí aplikace, mapové dlaždice se stahují z internetu); vzdálenost se počítá vzorcem Haversine podle souřadnic rozpoznaného města;
  - Home office: v kanceláři, hybrid, plně na dálku, včetně možnosti povolit s Home office širší oblast;
  - obor (Administrativa, Finance a účetnictví, IT a vývoj, Obchod a prodej, Marketing, HR a personalistika, Logistika a doprava, Výroba a technika, Zákaznická podpora) a vlastní klíčová slova oboru;
  - jazyk inzerátu: čeština, angličtina, slovenština, němčina, ostatní;
  - úvazek: HPP, zkrácený úvazek, IČO, DPP, DPČ, brigáda/stáž;
  - mzda (minimální částka, povinně uvedená mzda);
  - směnný provoz a požadavek na řidičský průkaz;
  - přímý zaměstnavatel vs. personální agentura, s upravitelným blacklistem firem;
  - vlastní požadovaná a vyloučená slova.
  
  Nic není zamčené, výchozí filtry lze kdykoli obnovit.
- **Čtyři záložky**: *Nabídky*, *Oblíbené* (s vlastními poznámkami), *Portály*, *Nastavení*.
- **Notifikace**: denní souhrn (výchozí v 8:00), upozornění hned při nové shodě, nebo vypnuto.
- **Frekvence kontrol**: každé 2, 4, 6 nebo 12 hodin, nebo 1× denně; výchozí je každé 4 hodiny. Kontroly běží na Wi-Fi i mobilních datech, případně jen na Wi-Fi.
- **Sdílení na Windows přes Wi-Fi**: aplikace umí spustit malý webový server na portu 8080. Na počítači ve stejné síti pak stačí otevřít zobrazenou adresu (např. `http://192.168.x.x:8080`) a prohlížet nabídky, ukládat oblíbené a psát poznámky.
- **Přihlášení na portály**: Jobs.cz, Prace.cz a LinkedIn se otevírají ve vestavěném WebView, přihlásíte se jednou a aplikace dál používá uložené cookies.


### Novinky ve verzi 0.3

- **Přesnější vyhledávání a filtrování**: dynamické sestavování dotazů pro portály podle aktivního profilu, vyhodnocení klíčových slov na hranicích slov a českých kořenech (bez falešných shod u krátkých zkratek jako `IT`/`HR`) a oborová synonyma (např. `Compliance` ↔ `GRC`, `ISO 27001`, `NIS2`, `EU CRA`, `DORA`).
- **Deduplikace napříč portály a hodnocení 0–100 %**: duplicitní inzeráty z více portálů se slučují do jedné karty s čipy zdrojů a sjednoceným skrýváním/oblíbenými; nabídky lze řadit podle **Hodnocení**, **Nejnovější** nebo **Mzdy** a řídit pravidly *Musí platit / Výhoda / Vyloučit*.
- **Přímé kariérní stránky firem**: verzované JSON balíčky (`cz-portals.json`, `direct-companies-cz.json` s 61 ověřenými českými zaměstnavateli v 8 sektorech) s kontrolou SHA-256 a automatickým rollbackem.
- **3úrovňová parsing pipeline, monitoring zdraví a samooprava**: strukturované zdroje (API / JSON-LD / sitemapy) → verzované CSS selektory → lokální Gemma 4 fallback; per-source health monitoring s nastavitelným cooldownem (6 h / 24 h / 72 h / ručně), chybovým panelem a samoopravou selektorů s dry-run kontrolou a schválením uživatelem (schválené selektory se ukládají do aktivního balíčku).
- **Šetření baterie, dat a telemetrie**: sloučené dávkové kontroly přes WorkManager, podmíněné HTTP 304 (`ETag` / `If-Modified-Since`), režimy **Jen Wi-Fi / Hybridní / Wi-Fi + data** s měsíčním limitem mobilních dat a přehled *Nastavení → Spotřeba dat* po jednotlivých zdrojích.
- **Lokální AI (Gemma 4)**: detekce systémového modelu přes ML Kit (`AICore`) + volitelné navazované stahování modelů `LiteRT-LM` (E2B / E4B) se správou úložiště a plným fungováním i bez staženého modelu.
- **OEM průvodce pozadím a dialog O aplikaci**: krok-za-krokem nastavení podle výrobce telefonu a trvalý vstup *Nastavení → O aplikaci*.

### Podporované portály

| Portál | Výchozí stav | Poznámka |
|---|---|---|
| Jobs.cz | zapnuto | přihlášení ve WebView |
| Prace.cz | zapnuto | přihlášení ve WebView |
| JenPráce.cz | zapnuto | funguje i bez přihlášení |
| LinkedIn | zapnuto | přihlášení ve WebView |
| Indeed.cz | zapnuto | |
| Jooble | vypnuto | agregátor |
| Profesia.cz | vypnuto | |
| Volnamista.cz | vypnuto | databáze Úřadu práce |
| Práce za rohem | vypnuto | nabídky se překrývají s Jobs.cz a Prace.cz |

Každý portál lze v záložce *Portály* zapnout nebo vypnout.

Aplikace stahuje šetrně, aby portály neblokovaly účet: nejvýš jeden požadavek na portál za 30–60 sekund, náhodné prodlevy, sekvenční čtení. Při odpovědích 429, 503 nebo CAPTCHA zpomalí a při opakovaném blokování portál na čas pozastaví (stav je vidět v záložce *Portály*).

Omezení: parsery portálů čtou HTML stránek a portály své stránky občas mění. Rozpoznání agentur, směn nebo jazyka z textu inzerátu není stoprocentní; nabídku lze kdykoli ručně skrýt.

## Instalace APK

Aplikace není v Google Play, instaluje se z APK souboru.

1. Stáhněte `JobScout-v0.3-debug.apk` do telefonu a otevřete ho.
2. Pokud se Android zeptá, povolte instalaci z tohoto zdroje (prohlížeč nebo Soubory).
3. Po instalaci aplikaci spusťte a projděte průvodce nastavením.
4. V záložce *Portály* se přihlaste na Jobs.cz a Prace.cz (případně LinkedIn), pokud je používáte.
5. V *Nastavení* povolte notifikace a doporučujeme povolit výjimku z optimalizace baterie (*Spolehlivý běh na pozadí*), jinak může systém pravidelné kontroly a ranní souhrn odkládat. V *Nastavení* najdete průvodce spolehlivým během na pozadí pro konkrétního výrobce (Samsung, Xiaomi, OnePlus, Huawei, Motorola, Pixel) včetně kontroly stavu WorkManageru.

Vyžaduje Android 8.0 (API 26) nebo novější.

## Sestavení ze zdrojových kódů

Potřebujete:

- JDK 17,
- Android SDK s platformou API 34 a build-tools 34.0.0,
- cestu k SDK v souboru `local.properties` (`sdk.dir=/cesta/k/android-sdk`) nebo v proměnné `ANDROID_HOME`.

Gradle se stáhne sám přes wrapper (Gradle 8.7, Android Gradle Plugin 8.5.2, Kotlin 1.9.24).

```bash
git clone <adresa repozitáře>
cd job-scout-android
./gradlew testDebugUnitTest assembleDebug
```

APK vznikne v `app/build/outputs/apk/debug/app-debug.apk`. Samotné testy spustíte příkazem `./gradlew testDebugUnitTest`.

Unit testy běží na JVM; test obrazovky *Nabídky* používá Robolectric s nativním vykreslováním. Ve verzi 0.4 prochází 103 unit testů ve 20 testovacích třídách (včetně sad `CloudAiClientTest`, `SecureApiKeyStoreTest`, `AiInferenceRouterTest`, regresní sady `SearchRelevanceRegressionTest` a screenshot testu `NabidkyScreenshotTest`).

## Struktura projektu

```
app/src/main/java/cz/jobscout/app/
  JobScoutApp.kt              inicializace aplikace
  data/                       repozitář, Room databáze, modely (FilterConfig, SearchProfile, výčty možností)
  domain/antiblock/           pravidla šetrného stahování, backoff, jistič
  domain/fetcher/             stahování portálů (OkHttp) a parsování HTML (Jsoup)
  domain/filter/              filtrovací engine, parsování mzdy, seznam českých měst a souřadnic
  server/                     lokální webový server pro Windows (NanoHTTPD)
  ui/                         MainActivity, ViewModel, WebView pro přihlášení, obrazovky v Compose
  worker/                     WorkManager úlohy pro kontroly a denní souhrn, notifikace
app/src/main/assets/leaflet/  Leaflet 1.9.4 a stránka mapy pro výběr okruhu
app/src/test/java/cz/jobscout/app/  unit testy
```

Použité knihovny: Kotlin 2.1, Jetpack Compose (Material 3), Room, WorkManager, OkHttp, Jsoup, NanoHTTPD, Gson, kotlinx-coroutines, LiteRT-LM (`litertlm-android:0.8.0`), ML Kit GenAI Prompt (`genai-prompt:1.0.0`); v testech JUnit 4 a Robolectric.

Data: Room databáze (`job_listings`, `portal_states`, `app_kv`). Profily hledání a nastavení se ukládají jako serializované hodnoty v `app_kv`. Nastavení z verze 0.1 se při aktualizaci převede do jednoho profilu.

## Novinky ve verzi 0.4

- **Plnohodnotný provoz s AI i bez AI**: bez staženého modelu a bez cloudového klíče běží celá aplikace (průvodce, uložená hledání, stahování a parsování, hodnocení, překladač HR žargonu i samoopravy parserů) deterministicky na pravidlech. Chybějící AI model nikdy nezpůsobí chybu ani pozastavení zdroje.
- **Lokální AI inference (Gemma 4 + AICore)**: stažený model Gemma 4 E2B/E4B (`.litertlm`) se spouští přímo v zařízení přes **LiteRT-LM** (`com.google.ai.edge.litertlm:litertlm-android:0.8.0`, Apache-2.0) a systémový **AICore** přes ML Kit GenAI Prompt (`com.google.mlkit:genai-prompt:1.0.0`). Již stažený model z v0.3 funguje bez nového stahování.
- **Cloudové AI (vlastní API klíč / BYOK)**: volitelné propojení s **Claude (Anthropic)**, **Gemini (Google)**, **ChatGPT (OpenAI)** a **Grok (xAI)**. API klíče se ukládají šifrovaně v **Android Keystore (AES-256-GCM)**, v UI jsou maskované, u každého poskytovatele je výběr modelu, test připojení a smazání klíče. Přenesená data se počítají v sekci *Spotřeba dat*.
- **Jednotný router a rozpočet dotazů**: volba aktivního enginu (*Automaticky*, *Gemma 4*, *AICore*, *Claude*, *Gemini*, *ChatGPT*, *Grok*, *Vypnuto*) a limit AI dotazů na jednu kontrolu (5 / 10 / 25).
- **Všech 5 AI hooků s poctivou indikací původu**:
  1. záložní Tier-3 parsování při změně HTML struktury;
  2. sémantická kalibrace hodnocení shody a české zdůvodnění *„Proč je relevantní“*;
  3. shrnutí inzerátu a překladač HR žargonu v detailu nabídky;
  4. tvorba kompletních filtrů (včetně pravidel Musí platit / Výhoda / Vyloučit) z českého popisu v průvodci i editoru hledání;
  5. návrh opravy CSS selektorů při rozbití portálu.
  Kdykoli AI není aktivní nebo selže, běží pravidla a štítek AI modelu se nezobrazí.

## Historie: co přinesla verze 0.3

- odolnější parsery a testy pro všech 9 portálů (prázdné výsledky, poškozené HTML, stránky s 429/503, CAPTCHA nebo přihlášením, změny rozložení);
- obecnější pravidla v profilu: musí platit / výhoda / vyloučit, a portály popsané v JSON konfiguraci místo pevného kódu;
- zadání hledání vlastními slovy vedle průvodce, zpracované modelem Gemma 4 přímo v telefonu (stažení na vyžádání, runtime LiteRT-LM), bez cloudových API; před nasazením se změří přesnost na českých zadáních;
- překlad HR žargonu a posouzení nejasných inzerátů stejným modelem;
- hodnocení shody u každé nabídky a řazení podle hodnocení, stáří inzerátu a mzdy;
- spolehlivější běh na pozadí s návodem podle výrobce (Samsung, Xiaomi/Redmi/POCO, Motorola);
- dialog *O aplikaci* v Nastavení, který se automaticky zobrazí jen při prvním spuštění;
- sloučení stejného inzerátu nalezeného na více portálech do jedné karty se štítky zdrojových portálů a společným stavem (skryto, zajímavé, osloveno).

## Ochrana před únikem klíčů

Repozitář obsahuje hook `.githooks/pre-commit`, který zablokuje commit API klíčů (Anthropic, OpenAI, xAI, Google, GitHub, AWS, Slack, Hugging Face), privátních klíčů, keystore, `.env` a APK. Po naklonování ho zapni:

```sh
git config core.hooksPath .githooks
```

Volitelně lze použít i `pre-commit` s gitleaks (`.pre-commit-config.yaml`): `pre-commit install`.

## Jak přispět

1. Udělejte fork repozitáře a pracujte ve vlastní větvi.
2. Dělejte menší, tematicky ucelené commity se srozumitelnou zprávou, co se změnilo a proč.
3. Před pull requestem spusťte `./gradlew testDebugUnitTest assembleDebug`. Novou logiku filtrů nebo parserů doplňte testem.
4. V pull requestu popište změnu a jak jste ji ověřili.

Portály mění HTML. Pokud některý portál přestane vracet nabídky, založte issue s názvem portálu, adresou vyhledávací stránky a pokud možno uloženou kopií stránky (bez osobních údajů a cookies z přihlášení). Selektor karet daného portálu je v `PortalHtmlParser.kt`.

Při práci s portály dodržujte šetrné stahování popsané výše a podmínky použití jednotlivých webů.

## Licence

Projekt je šířen pod licencí **GNU General Public License v3.0 nebo novější** (`GPL-3.0-or-later`). Úplné znění je v souboru [LICENSE](LICENSE).

GPLv3 byla zvolena proto, aby aplikace i její odvozené verze zůstaly otevřené. Závislosti projektu jsou s ní kompatibilní: Apache-2.0 (AndroidX, Compose, Room, WorkManager, OkHttp, Kotlin), MIT (Jsoup), BSD-3-Clause (NanoHTTPD) a BSD-2-Clause (Leaflet). Pro plánovaný runtime LiteRT-LM platí Apache-2.0; váhy modelu Gemma 4 se do aplikace nepřibalují, uživatel si je stáhne sám.

## Co je nového ve verzi 0.5
- **Fulltextové hledání v inzerátech**: okamžité vyhledávání bez ohledu na českou diakritiku (víceslovné AND hledání přes název, firmu, lokalitu, popis, mzdu, důvody shody i zdroje) na obrazovkách Nabídky i Oblíbené.
- **Bohatší detail inzerátu (ModalBottomSheet)**: načtení a kešování plného textu inzerátu na vyžádání, rozpad hodnocení shody, typ úvazku (HPP / IČO / zkrácený úvazek / DPP), sledování stavu přihlášky (*Nová → Uloženo → Posláno CV → Pohovor → Zamítnuto*) a sdílení přes Android Share Sheet.
- **Otevřít v Chrome i v aplikaci**: každá nabídka i jednotlivé zdroje lze otevřít buď ve vestavěném prohlížeči, nebo jedním klepnutím přímo v Google Chrome (včetně tlačítka v horní liště vestavěného WebView).
- **Nové dnes & normalizace mezd**: rychlý filtr „Nové dnes“ a chytré řazení podle mzdy včetně přepočtu hodinových a MD sazeb na srovnatelnou měsíční mzdu.
- **Bezpečnostní audit a opravy portálů**: ochrana všech 5 AI funkcí proti prompt injection, validace externích URL (SafeUrlValidator) proti javascript:/file:/intent: a SSRF, redakce API klíčů v chybách, vypnuté zálohování a cleartext provoz v AndroidManifest.xml, oprava XSS v lokálním Wi-Fi serveru a oprava 404 vyhledávacích URL u portálů Volnámísta.cz a Práce za rohem.
