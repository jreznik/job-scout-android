# JobScout

Lokální Android aplikace pro hledání práce v Česku bez zbytečných prostředníků, registrací a vlastního serveru. Nabídky stahuje přímo tvůj telefon a veškerá osobní data zůstávají jen v něm.

JobScout vznikl jako **vibecoded aplikace vytvořená s Grokem** — s důrazem na praktické každodenní používání, soukromí a srozumitelné ovládání v češtině.

---

## Hlavní funkce

- **Vyhledávání se synonymy:** hledání v názvech, popisech i benefitech včetně českých a anglických podobných výrazů (např. *práce z domova / home office / remote*, *účetní / fakturace*).
- **Uložená hledání a kontroly na pozadí:** libovolný počet vlastních hledání (lokalita, dojezd v km, obor, úvazek, mzda, vyloučení agentur nebo konkrétních firem) s volitelným automatickým hlídáním nových nabídek a notifikacemi.
- **Třídění nabídek a systémové hledání *Automatické*:** jednoduché označování karet (**✕ Nezajímá** / **♡ Zajímá mě**) učí aplikaci lokálně tvé preference a průběžně doplňuje připnuté hledání *Automatické*.
- **Přehled přihlášek (*V procesu*):** sledování stavu každé rozjednané pozice (fáze od zájmu přes poslané CV po pohovor a nabídku), plánování kol pohovorů s jedním klepnutím do kalendáře, poznámky a rychlé kontakty.
- **Volitelný lokální profil a tipy k CV:** možnost vyplnit pracovní profil ručně, importovat životopis (PDF, DOCX, TXT) nebo veřejný LinkedIn a u konkrétní nabídky hned vidět, které dovednosti už máš a co v CV zvýraznit.
- **Úvodní průvodce a vzhled:** přeskočitelný tříkrokový průvodce při prvním spuštění (kdykoli dostupný znovu z *Nastavení*), světlý i tmavý režim.
- **Sdílení na Wi-Fi a vestavěný MCP server:** prohlížení nabídek v prohlížeči na počítači ve stejné síti a volitelný endpoint `/mcp` (Streamable HTTP, JSON-RPC 2.0 s Bearer tokenem) pro připojení externích AI asistentů kompatibilních s MCP (např. Claude, Cursor, Grok) k nabídkám, uloženým hledáním a anonymizovanému pracovnímu profilu.

---

## Odkud bere nabídky

Aplikace čte veřejné nabídky přímo z telefonu bez centrálního serveru:

- **9 pracovních portálů:** Jobs.cz, Prace.cz, JenPráce.cz, Profesia.cz, Práce za rohem, Volná místa (ÚP ČR), LinkedIn, Indeed.cz a Jooble.
- **63 přímých kariérních stránek firem v ČR** napříč obory (lze zapínat podle sektoru nebo konkrétní firmy v záložce *Zdroje*).

---

## Jak se používá

1. **První spuštění:** projdi krátkým úvodním průvodcem (profil, první hledání na živých datech, volba AI režimu) — každý krok i celého průvodce můžeš kdykoli přeskočit.
2. **Třídění nabídek:** v záložce *Nabídky* označuj pozice pomocí **♡ Zajímá mě** nebo **✕ Nezajímá**. Zajímavé nabídky se automaticky přesunou do *V procesu* a současně učí hledání *Automatické*.
3. **Sledování přihlášek:** v záložce *V procesu* si zaznamenávej datum odeslání CV, kontakty, termíny pohovorů a poznámky.
4. **Tipy pro CV a AI:** v detailu jakékoli nabídky rozbal *Tipy pro tvoje CV k této pozici*; pokud chceš i podrobnější rozbor pomocí AI, zapni si ji kdykoli v *Nastavení*.

---

## Využití AI a soukromí

Aplikace funguje plně i **bez AI** — vyhledávání, filtry, synonyma, učení z voleb ♡/✕ i porovnání dovedností z profilu vůči inzerátu běží offline a zdarma pomocí pevných pravidel.

Pokud chceš pokročilejší shrnutí inzerátů, vytěžení CV nebo konkrétní návrhy úprav životopisu, můžeš si v *Nastavení* zvolit jeden ze dvou AI režimů:

- **Lokální model přímo v telefonu (Gemma 4 E2B/E4B přes LiteRT-LM, případně systémový Gemini Nano přes AICore):** model se jednou stáhne do zařízení, pak běží zdarma a 100 % soukromě bez odesílání dat ven. Kvalita a rychlost závisí na výkonu telefonu a nedosahuje přesnosti velkých cloudových modelů.
- **Vlastní API klíč (Claude / Anthropic, Gemini / Google, ChatGPT / OpenAI, Grok / xAI):** text se posílá zvolenému poskytovateli na tvůj vlastní účet (platíš jen reálnou spotřebu), na oplátku dostaneš nejvyšší kvalitu analýzy i doporučení k úpravě CV.

**Soukromí:** databáze nabídek, uložená hledání, poznámky i pracovní profil zůstávají lokálně v telefonu. Profil je zcela volitelný a osobní údaje jako **jméno, věk ani pohlaví nikdy nevstupují** do filtrování, hodnocení, učení ani do žádného AI dotazu.

---

## Sestavení a licence

Vyžaduje JDK 17 a Android SDK (API 34):

```bash
./gradlew testDebugUnitTest assembleDebug
```

Repozitář používá lokální pre-commit hook (`.githooks/pre-commit`) s kontrolou tajných klíčů přes `gitleaks` (`git config core.hooksPath .githooks`).

Vydáno pod licencí **GNU GPLv3 (GPL-3.0-or-later)** — viz soubor `LICENSE`.
