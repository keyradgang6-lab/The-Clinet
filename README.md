# Nexus Utility Client (Fabric 1.21.1)

A Wurst-inspired, **client-side** utility mod for Minecraft Java 1.21.1 (Fabric).

* **162 modules** in 8 categories (Combat, Movement, Render, Player, World, Exploit, Misc, HUD)
* Dark **ClickGUI** (`Right Shift`) with draggable panels, category tabs, live search, sliders, key binding
* **AI / Scanner / Autonomous Agent** screen (`-` Minus key) – works offline, optional LLM endpoint
* **Auto Miner** (choose blocks in settings, walks to them, looks first, never uses nearly-broken tools)
* **Auto Tool** (best tool for the block, pulls it from the inventory, skips tools with low durability)
* **XRay / Ore ESP** designed for anti-XRay servers, **Base Finder**, Storage ESP, Tracers, Fullbright, Freecam …
* **English / فارسی** switch button in the top-right corner of the ClickGUI and the AI screen
* Top-right **notifications** when the scanner / agent finds something

> فارسی: توضیح کامل فارسی پایین همین فایل است ⬇️

---

## 1. Controls

| Key | Action |
| --- | --- |
| `Right Shift` | Open / close the ClickGUI |
| `-` (Minus) | Open / close the AI screen (Chat AI · World/Base Finder · Autonomous Agent) |
| `Esc` | Close the current screen |
| ClickGUI: left click | toggle module |
| ClickGUI: right click | open module settings / collapse a panel |
| ClickGUI: middle click | bind a key to the module |
| ClickGUI: just type | live search |

All settings, key binds, panel positions and the language are stored in `.minecraft/config/nexus.json`.

## 2. Build the jar

### Option A – GitHub Actions (no local setup)

1. Create a new GitHub repository and upload **the contents of this folder** (keep the `.github` folder!).
2. Open the **Actions** tab. The workflow *Build Nexus Client* runs automatically on every push
   (or press *Run workflow*).
3. When it is green, open the run and download the artifact **nexus-client-jar** → unzip → `nexus-client-1.0.0.jar`.
4. Tag a commit `v1.0.0` and the jar is also attached to a GitHub Release automatically.

### Option B – locally

```bash
# JDK 21 required
./gradlew build          # Windows: gradlew.bat build
# result: build/libs/nexus-client-1.0.0.jar
```

## 3. Install

1. Install **Minecraft 1.21.1**, **Fabric Loader ≥ 0.16** and **Fabric API 0.116.x for 1.21.1**.
2. Put `nexus-client-1.0.0.jar` into `.minecraft/mods`.
3. Start the game, join a world, press `Right Shift`.

## 4. Architecture

```
dev.nexus
├─ NexusClient            entrypoint: keybinds, tick loop, HUD + world render hooks
├─ module/                Module base class, Category, ModuleManager (+ impl/*Modules.java, 162 modules)
├─ setting/               Bool / Number / Mode / String settings (persisted as JSON)
├─ gui/                   ClickGuiScreen, AiScreen, Hud
├─ render/                RenderUtil (batched ESP boxes/lines), Notifications (top-right), BlockScan
├─ ai/                    Brain (offline assistant), NameResolver (EN/FA block names), Scanner, BaseDetector, LlmClient
├─ agent/                 AgentEngine, Navigator (A*), HumanLook, BlockBreaker, MineTask, ToolUtil,
│                         CombatGuard, Crafter, Smelter, ProgressGoal, ServerProbe, TaskParser
├─ config/                NexusConfig (JSON), ScanLimits (scan constants)
├─ mixin/                 3 tiny mixins: block-breaking guard, knockback (Velocity), accessors
└─ util/                  Draw (2D + Persian shaping), Lang (EN/FA), Util, Actions
```

### How a client mod works (short)

The mod runs only on your client. Fabric calls `NexusClient.onInitializeClient()`; from there the mod hooks the
client tick (`START_CLIENT_TICK`), the HUD (`HudRenderCallback`) and the world renderer
(`WorldRenderEvents.AFTER_TRANSLUCENT`). Each module overrides `onTick / onRender3D / onRender2D`. ESP modules
only *queue* boxes and lines; `RenderUtil.flush` draws everything in two batched draw calls without depth test
(visible through walls). Gradle + Fabric Loom downloads Minecraft, applies Yarn mappings, compiles the Java sources,
remaps them to the runtime names and packs the `.jar` (`remapJar`).

## 5. AI screen

* **Chat AI** – offline knowledge base + live game state (position, health, inventory, recipes via the recipe manager,
  module explanations). Optional LLM (OpenAI-compatible `/v1/chat/completions`) – type `/help` in the input box:
  `/llm on`, `/endpoint <url>`, `/key <api-key>`, `/model <name>`.
* **World / Base Finder** – type any block, ore, station or `base`. Persian names work (`الماس`, `صندوق`, `بیس` …).
  The scanner is non-blocking and chunk-safe: it reads only already-loaded chunks, nearest first, skips whole
  sections via the palette, and uses at most 2.5 ms per tick. The configured session budgets are
  `ScanLimits.BLOCK_SEARCH_LIMIT = 999999999999999` and `ScanLimits.BASE_SEARCH_LIMIT = 98989898989898`.
  Matches are drawn **red** through walls with tracers and announced top-right with guidance.
* **Autonomous Agent** – natural language tasks (EN/FA): `chop wood`, `mine iron 20`, `go 100 64 -200`,
  `collect items`, `analyze this server and progress`, and `stop` (`وایسا`).
  * smooth, human-like camera (low-pass filtered speed, mouse-sensitivity quantisation, tiny noise), natural walking,
    it must **look at a block before mining it**
  * safe server command probing (help / rules / stats / balance / warp / spawn / rtp) – one command every 7-11 s, max 8
  * self-defence: if something hits you it equips the best weapon and fights back
  * it **never writes in chat**; chat addressed to it is only logged in the agent log
  * auto-eat, auto-respawn, junk dropping when the inventory is full

## 6. Anti-XRay notes

Servers with anti-xray (Paper `engine-mode: 1` hides ores that are not exposed; `engine-mode: 2` additionally adds fake ores)
never send the real hidden ore blocks. The client only knows real blocks next to air and the blocks the server "reveals"
around you as you move. `XRay` therefore shows (a) ores touching air/liquid and (b) everything within *Max Distance* blocks of you
(the server already updated that area). Deep hidden ores appear while you approach / tunnel. `NetherESP` does the same for
Ancient Debris, Quartz and Nether Gold.

## 7. Honest limitations

* Compiled and packaged here; behaviour in a live game depends on the server. Many "Exploit" modules only work on weakly protected servers.
* The agent progression plan (wood → stone → iron → smelting → diamonds → ore loop) is rule based; unusual maps (void worlds, spawn protection, heavy mods) can stop it – it then skips the stage or stops with a message.
* Using utility mods on public servers can violate their rules and get you banned. Use responsibly (singleplayer, your own server, or where it is allowed).

---

# راهنمای فارسی

## نصب و ساخت jar

**روش ۱ – GitHub Actions (بدون نصب چیزی):**
1. یک مخزن جدید در GitHub بساز و **محتوای همین پوشه** را آپلود کن (پوشه `.github` حتماً باشد).
2. به تب **Actions** برو؛ workflow به اسم *Build Nexus Client* خودکار اجرا می‌شود (یا Run workflow).
3. بعد از سبز شدن، وارد اجرا شو و artifact به نام **nexus-client-jar** را دانلود کن؛ داخلش `nexus-client-1.0.0.jar` است.
4. اگر tag به شکل `v1.0.0` بزنی، jar به Release هم اضافه می‌شود.

**روش ۲ – روی کامپیوتر خودت:** JDK 21 نصب کن و `./gradlew build` را بزن (ویندوز: `gradlew.bat build`).
خروجی: `build/libs/nexus-client-1.0.0.jar`

**نصب:** ماینکرفت ۱٫۲۱٫۱ + Fabric Loader + Fabric API (نسخه 1.21.1) نصب کن و jar را داخل `.minecraft/mods` بگذار.

## کلیدها
* `Right Shift` ← منوی چیت‌ها (۱۶۲ ماژول) – دکمه **EN | فا** بالا سمت راست زبان را عوض می‌کند.
* `-` (منفی) ← صفحه هوش مصنوعی با سه حالت: چت · یابنده بلوک/بیس · ایجنت خودکار.
* در منو: کلیک چپ = روشن/خاموش، کلیک راست = تنظیمات، کلیک وسط = انتخاب کلید، تایپ = جستجو.

## AutoMiner و AutoTool
* **AutoMiner** (دسته World): در تنظیم `Blocks` اسم بلوک‌ها را بنویس (مثلاً `diamond_ore, iron_ore`). نزدیک‌ترین بلوک را پیدا می‌کند،
  به سمتش می‌رود (`Auto Walk`)، **اول با چرخش نرم به آن نگاه می‌کند** و فقط وقتی دقیقاً روی بلوک است می‌کند،
  با بهترین ابزار (حتی از اینونتوری می‌آورد)، و ابزاری که دوامش زیر `Min Durability %` باشد را **استفاده نمی‌کند**
  (سراغ ابزار بعدی می‌رود؛ اگر هیچ ابزار سالمی نماند متوقف می‌شود و اعلان می‌دهد).
* **AutoTool** (دسته Player): وقتی چیزی را می‌کنی/می‌زنی بهترین ابزار را خودکار در دستت می‌گذارد، از اینونتوری به هات‌بار می‌آورد
  و ابزار تقریباً خراب را رد می‌کند.

## هوش مصنوعی
* **چت:** هر سوال بپرس (وضعیت، دستور ساخت، مختصات، توضیح ماژول‌ها، معادن …). LLM اختیاری با `/llm on` و `/endpoint` و `/key`.
* **یابنده:** اسم بلوک/معدن/سازه یا `بیس` را بنویس؛ موارد پیدا شده قرمز و از پشت دیوار با خط نشان داده می‌شوند و بالا سمت راست اعلان می‌آید.
* **ایجنت:** دستور فارسی/انگلیسی بده: «برو چوب بزن»، «آهن بکن»، «این سرور رو آنالیز کن و خودت توش پیشرفت کن». با «وایسا» متوقف می‌شود.
  در چت هیچ جوابی نمی‌دهد، حرکت و چرخش دوربین انسانی است و اگر کسی بزندش با بهترین سلاح دفاع می‌کند.
