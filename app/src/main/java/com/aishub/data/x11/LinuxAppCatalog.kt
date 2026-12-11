package com.aishub.data.x11

/**
 * The Linux App Store's catalog: each app's package in each place the store installs to (null: not offered there),
 * its icon in the Papirus icon theme (loaded from its repository through jsDelivr and cached), and words people search
 * for it with. termux: AiShub's own Linux environment (Termux's main, x11 and tur repositories); debian: Debian and Kali;
 * ubuntu: the Ubuntu chroot and the Ubuntu distribution (Ubuntu ships Firefox, Chromium and Thunderbird only as snaps,
 * which can't run here). Web apps are launchers on the desktop that open a website (in the Linux browser, or with
 * [App.android] in the phone's browser, which streams cloud games far better).
 */
object LinuxAppCatalog {
    enum class Category(val label: String) {
        AISHUB("Ai'sHub apps"), INTERNET("Internet"), OFFICE("Office"), GRAPHICS("Graphics & 3D"), MEDIA("Sound & video"),
        DEVELOPMENT("Development"), ANDROID_MOD("Android modding"), SECURITY("Security & networks"), SCIENCE("Science & education"), UTILITIES("Utilities"), GAMES("Games"),
        EMULATORS("Emulators & retro"), ONLINE("Free online & cloud games"), WINDOWS("Windows apps"), CLOUD("Web apps")
    }

    data class App(
        val name: String,
        val category: Category,
        val icon: String,
        val description: String,
        val termux: String?,
        val debian: String?,
        val ubuntu: String?,
        val keywords: String = "",
        /** A web app: the address its launcher opens. */
        val web: String? = null,
        /** The web app opens in the phone's browser (cloud gaming), not in the Linux one. */
        val android: Boolean = false,
        /** The web app's menu categories (freedesktop names). */
        val menu: String = "Network;",
        /** What it costs, shown on its row ("Free", "Paid subscription"…); null: free software. */
        val price: String? = null
    ) {
        val isPaid: Boolean get() = price?.startsWith("Paid") == true
        val id: String get() = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val isWeb: Boolean get() = web != null
        fun matches(q: String): Boolean = q.isNotBlank() && listOf(name, description, keywords, termux.orEmpty(), debian.orEmpty())
            .any { it.contains(q, ignoreCase = true) }
    }

    /** Something people look for that can't run on a phone's Linux, what to use instead (names of [APPS]) and why. */
    data class Alternative(val keywords: List<String>, val title: String, val text: String, val apps: List<String>)

    private const val PAPIRUS = "https://cdn.jsdelivr.net/gh/PapirusDevelopmentTeam/papirus-icon-theme@master/Papirus/64x64/apps/"

    /** Ai'sHub's own app icons, in the APK (assets/aishub-apps, drawn by crafts/icons/make_icons.py). */
    private const val OWN_ICONS = "file:///android_asset/aishub-apps/"

    /** The icon [name] (an Icon= value of a launcher, or a path) as a Papirus picture URL, or Ai'sHub's own. */
    fun iconUrl(name: String): String? {
        val base = name.substringAfterLast('/').removeSuffix(".png").removeSuffix(".svg").removeSuffix(".xpm").trim()
        if (base.isEmpty() || !Regex("[A-Za-z0-9._+-]+").matches(base)) return null
        if (base.startsWith("aishub-")) return "$OWN_ICONS$base.svg"
        if (base.startsWith("com.aishub.")) return "$OWN_ICONS${base.replace("com.aishub.", "aishub-")}.svg"
        return "$PAPIRUS$base.svg"
    }

    private fun app(
        name: String, category: Category, icon: String, description: String,
        termux: String?, debian: String? = termux, ubuntu: String? = debian, keywords: String = ""
    ) = App(name, category, icon, description, termux, debian, ubuntu, keywords)

    private fun web(name: String, category: Category, icon: String, description: String, url: String, android: Boolean = false, keywords: String = "", menu: String = "Network;", price: String? = null) =
        App(name, category, icon, description, null, null, null, keywords, web = url, android = android, menu = if (android) "Game;" else menu, price = price)

    /** One of Ai'sHub's own apps: a .deb from this repository's release "crafts" (Debian, Kali and Ubuntu). */
    private fun own(id: String, name: String, description: String, keywords: String) =
        App(name, Category.AISHUB, "aishub-$id", description, null, "aishub-$id", "aishub-$id", keywords)

    private val I = Category.INTERNET
    private val O = Category.OFFICE
    private val G = Category.GRAPHICS
    private val M = Category.MEDIA
    private val D = Category.DEVELOPMENT
    private val AM = Category.ANDROID_MOD
    private val SE = Category.SECURITY
    private val S = Category.SCIENCE
    private val U = Category.UTILITIES
    private val GA = Category.GAMES
    private val E = Category.EMULATORS
    private val W = Category.WINDOWS
    private val C = Category.CLOUD
    private val ON = Category.ONLINE

    val APPS: List<App> = listOf(
        // ---------------- Ai'sHub apps (crafts/apps.json; built by .github/workflows/crafts.yml) ----------------
        own("photo", "Ai'sHub Photo", "Photo editor with layers, masks, brushes and type; opens and saves Photoshop PSD files", "photoshop gimp paint.net pinta photo image edit psd layers retouch paint"),
        own("light", "Ai'sHub Light", "Photo library and RAW developer, non-destructive (like Lightroom)", "lightroom darktable rawtherapee raw photo library develop shotwell"),
        own("vector", "Ai'sHub Vector", "Vector drawing: illustrations, logos, SVG and PDF (like Illustrator)", "illustrator inkscape coreldraw vector svg logo"),
        own("fig", "Ai'sHub Fig", "Design and prototype app and website interfaces (like Figma)", "figma penpot ui ux design prototype interface"),
        own("design", "Ai'sHub Design", "Page layout for magazines, books, flyers and print (like InDesign)", "indesign scribus publisher layout magazine book flyer"),
        own("animate", "Ai'sHub Animate", "Draw and animate 2D vector art on a timeline", "animate flash animation cartoon synfig pencil2d"),
        own("effects", "Ai'sHub Effects", "Motion graphics and visual effects compositing (like After Effects)", "after effects natron motion graphics vfx compositing"),
        own("film", "Ai'sHub Film", "Video editor: cut, color and sound (like Premiere)", "premiere kdenlive shotcut openshot capcut vegas davinci video edit movie"),
        own("sound", "Ai'sHub Sound", "Record, edit and mix audio and MIDI: a full music studio (DAW)", "fl studio ableton audacity lmms ardour daw music audio record mix midi beat"),
        own("word", "Ai'sHub Word", "Word processor: write and design documents, opens and saves Word files", "word docx document writer libreoffice abiword office microsoft"),
        own("sheets", "Ai'sHub Sheets", "Spreadsheets: calculate, analyse and chart data; opens Excel files", "excel xlsx spreadsheet calc gnumeric libreoffice office microsoft"),
        own("slides", "Ai'sHub Slides", "Create and present slide decks (like PowerPoint)", "powerpoint pptx presentation slides keynote impress libreoffice office"),
        own("pdf", "Ai'sHub PDF", "Read, organize, combine, split, sign and secure PDFs", "pdf reader viewer editor acrobat merge split sign evince okular"),
        own("cad", "Ai'sHub CAD", "2D drafting: draw, dimension and plot; opens DXF and DWG files (like AutoCAD)", "autocad dwg dxf cad drafting librecad engineering"),
        own("texture", "Ai'sHub Texture", "Paint PBR textures directly on 3D models (like Substance Painter)", "substance painter texture 3d pbr paint model"),
        own("material", "Ai'sHub Material", "Design procedural PBR materials with node graphs (like Substance Designer)", "substance designer material node pbr procedural 3d"),
        own("craft", "Ai'sHub Craft Anything", "Find out how any website, app or game works, then have AI build your own version (the open-source Craft Anything, github.com/storytold/craft-anything)", "ai clone reverse engineer agent build app website game craft-anything storytold"),

        // ---------------- Security & networks ----------------
        app("Airgorah", SE, "airgorah", "WiFi auditing workbench on the aircrack-ng suite: see a network's clients, deauthenticate them and crack WPA handshakes — needs root and a wireless card with monitor mode (a phone's built-in WiFi usually can't), and only networks you own", null, "ghdeb:martin-olivier/airgorah", "ghdeb:martin-olivier/airgorah", "wifi wireless audit wpa wep crack aircrack pentest security deauth"),
        app("Aircrack-ng", SE, "aircrack-ng", "The WiFi auditing suite Airgorah is built on: capture handshakes and crack WPA/WEP passwords (needs a monitor-mode adapter)", "aircrack-ng", keywords = "wifi wireless wpa wep crack capture handshake security"),
        app("Wifite", SE, "wifite", "Automated WiFi auditing through aircrack-ng, reaver and more (needs root and a monitor-mode adapter)", null, "wifite", null, "wifi wireless automated audit wpa wps security"),
        app("Nmap", SE, "nmap", "Network mapper: discover hosts, open ports, services and operating systems", "nmap", keywords = "port scan hosts discovery network security"),

        // ---------------- Internet ----------------
        app("Firefox", I, "firefox", "Fast, private web browser from Mozilla", "firefox", "firefox-esr", null, "browser web"),
        app("Chromium", I, "chromium", "The open-source browser behind Google Chrome", "chromium", "chromium", null, "chrome browser google"),
        app("Falkon", I, "falkon", "A light Qt web browser", "falkon", keywords = "browser"),
        app("Epiphany", I, "web-browser", "GNOME Web: a simple, clean browser", "epiphany", "epiphany-browser", keywords = "gnome web browser"),
        app("NetSurf", I, "netsurf", "A tiny, very fast browser for slow phones", "netsurf", "netsurf-gtk", keywords = "browser light"),
        app("Dillo", I, "dillo", "The smallest graphical web browser", "dillo", keywords = "browser light"),
        app("Thunderbird", I, "thunderbird", "Email, calendar and news", "thunderbird", "thunderbird", null, "mail email outlook"),
        app("Telegram", I, "telegram", "Telegram's desktop messenger", "telegram-desktop", keywords = "chat messenger"),
        app("Pidgin", I, "pidgin", "Chat on many networks at once", "pidgin", keywords = "chat irc xmpp"),
        app("HexChat", I, "hexchat", "IRC chat client", null, "hexchat", keywords = "irc chat"),
        app("qBittorrent", I, "qbittorrent", "Torrent downloads", "qbittorrent", keywords = "torrent download utorrent"),
        app("Transmission", I, "transmission", "A simple torrent client", "transmission-gtk", keywords = "torrent download"),
        app("KTorrent", I, "ktorrent", "KDE's torrent client", "ktorrent", keywords = "torrent download"),
        app("FileZilla", I, "filezilla", "FTP and SFTP file transfers", null, "filezilla", keywords = "ftp sftp upload server"),
        app("Remmina", I, "org.remmina.Remmina", "Remote desktop to Windows (RDP), VNC and SSH", null, "remmina", keywords = "rdp remote desktop windows vnc teamviewer anydesk"),
        app("FreeRDP", I, "preferences-desktop-remote-desktop", "Remote desktop to a Windows PC (xfreerdp)", "freerdp", null, null, "rdp remote desktop windows"),
        app("TigerVNC viewer", I, "tigervnc", "Connect to a VNC desktop (Raspberry Pi, PC)", "tigervnc", "tigervnc-viewer", keywords = "vnc remote desktop raspberry pi"),
        app("Akregator", I, "akregator", "News feed reader (RSS)", "akregator", keywords = "rss news feed"),

        // ---------------- Office ----------------
        app("Calibre", O, "calibre-gui", "E-book library, reader and converter", "calibre", keywords = "ebook epub kindle book reader"),
        app("GnuCash", O, "gnucash", "Personal and small business accounting", "gnucash", keywords = "money finance accounting budget"),
        app("Xournal++", O, "xournalpp", "Handwritten notes and PDF annotation", "xournalpp", keywords = "notes handwriting pdf sign stylus"),
        app("CherryTree", O, "cherrytree", "Hierarchical notes", "cherrytree", keywords = "notes notebook onenote"),
        app("Ghostwriter", O, "ghostwriter", "Distraction-free Markdown writing", "ghostwriter", keywords = "markdown writer"),
        app("Gedit", O, "org.gnome.gedit", "GNOME's text editor", "gedit", keywords = "text editor notepad"),
        app("GNOME Text Editor", O, "org.gnome.TextEditor", "A simple modern text editor", "gnome-text-editor", keywords = "text editor notepad"),
        app("Pluma", O, "accessories-text-editor", "MATE's text editor", "pluma", keywords = "text editor notepad"),
        app("FeatherPad", O, "featherpad", "A light Qt text editor", "featherpad", keywords = "text editor notepad"),

        // ---------------- Graphics & 3D ----------------
        app("Krita", G, "krita", "Digital painting and drawing", "krita", keywords = "paint draw photoshop procreate art"),
        app("Blender", G, "blender", "3D modeling, animation and rendering (in Debian, Kali or Ubuntu)", null, "blender", keywords = "3d model animation render maya cinema4d"),
        app("FreeCAD", G, "freecad", "3D CAD for engineering and 3D printing", null, "freecad", keywords = "cad autocad solidworks 3d print engineering"),
        app("OpenSCAD", G, "openscad", "3D CAD by writing code", "openscad", keywords = "cad 3d print"),
        app("MyPaint", G, "mypaint", "Painting with natural brushes", null, "mypaint", keywords = "paint draw art"),
        app("Hugin", G, "hugin", "Stitch photos into panoramas", "hugin", keywords = "panorama photo"),
        app("Dia", G, "dia", "Diagrams and flowcharts, like Visio", "dia", keywords = "visio diagram flowchart uml"),
        app("Gwenview", G, "gwenview", "KDE's image viewer", "gwenview", keywords = "image viewer photos"),
        app("Eye of GNOME", G, "org.gnome.eog", "GNOME's image viewer", "eog", keywords = "image viewer photos"),
        app("Ristretto", G, "ristretto", "A quick image viewer", "ristretto", keywords = "image viewer photos"),
        app("Flameshot", G, "flameshot", "Screenshots with arrows, text and blur", "flameshot", keywords = "screenshot capture"),

        // ---------------- Sound & video ----------------
        app("VLC", M, "vlc", "Plays almost every video and audio file", "vlc-qt", "vlc", keywords = "video player media movie"),
        app("mpv", M, "mpv", "A minimal, fast media player", "mpv", keywords = "video player"),
        app("Celluloid", M, "io.github.celluloid_player.Celluloid", "A friendly video player (mpv)", "celluloid", keywords = "video player"),
        app("Parole", M, "org.xfce.parole", "XFCE's media player", "parole", keywords = "video player"),
        app("HandBrake", M, "fr.handbrake.ghb", "Convert and shrink videos", "handbrake", "handbrake", keywords = "video convert compress"),
        app("OBS Studio", M, "obs", "Screen recording and streaming", "obs-studio", keywords = "record stream twitch youtube"),
        app("Mixxx", M, "mixxx", "DJ software", "mixxx", keywords = "dj music mix"),
        app("MuseScore", M, "musescore", "Write sheet music", "musescore", keywords = "music notation sheet"),
        app("Audacious", M, "audacious", "A light music player", "audacious", keywords = "music player winamp"),
        app("Strawberry", M, "strawberry", "Music library player", "strawberry", keywords = "music player"),
        app("Rhythmbox", M, "rhythmbox", "GNOME's music player", "rhythmbox", keywords = "music player"),
        app("Kid3", M, "kid3", "Edit music tags", "kid3", "kid3-qt", keywords = "mp3 tag"),
        app("PulseAudio volume control", M, "multimedia-volume-control", "Volume of every app and device", "pavucontrol", keywords = "sound volume audio"),

        // ---------------- Development ----------------
        app("Code - OSS", D, "code-oss", "The open-source build of Visual Studio Code", "code-oss", null, null, "vscode visual studio code editor ide"),
        app("Geany", D, "geany", "A small, fast IDE", "geany", keywords = "ide editor code"),
        app("Kate", D, "kate", "KDE's advanced text editor", "kate", keywords = "editor code"),
        app("Gvim", D, "gvim", "Vim with a window", "vim-gtk", "vim-gtk3", keywords = "vim editor"),
        app("Thonny", D, "thonny", "Python IDE for beginners", "thonny", keywords = "python ide"),
        app("Code::Blocks", D, "codeblocks", "C and C++ IDE", "codeblocks", keywords = "c c++ cpp ide"),
        app("Godot", D, "godot", "Game engine", "godot", null, null, "game engine unity"),
        app("Meld", D, "org.gnome.meld", "Compare files and folders", "meld", keywords = "diff compare git"),
        app("GHex", D, "org.gnome.GHex", "Hex editor", "ghex", keywords = "hex binary"),
        app("DBeaver", D, "dbeaver", "Database manager", "dbeaver", null, null, "database sql mysql postgres"),
        app("DB Browser for SQLite", D, "sqlitebrowser", "Open and edit SQLite databases", null, "sqlitebrowser", keywords = "sqlite database"),
        app("Wireshark", D, "wireshark", "Network traffic analyzer", "wireshark-qt", "wireshark", keywords = "network packet sniff"),
        app("Neovim", D, "nvim", "Modern Vim (terminal)", "neovim", keywords = "vim editor terminal"),
        app("Helix", D, "utilities-terminal", "Modern modal editor (terminal)", "helix", null, null, "editor terminal"),
        app("Node.js", D, "utilities-terminal", "JavaScript runtime (terminal)", "nodejs", keywords = "javascript npm"),
        app("OmniRoute", D, "network-server", "AI gateway: one OpenAI-compatible endpoint for 375 providers and 1,400+ models, with smart routing, quota-aware fallback and caching; runs on the phone, dashboard in the browser (terminal)", "omniroute", null, null, "omniroute ai gateway openai router free models claude gpt gemini auto routing"),
        app("Python", D, "utilities-terminal", "Python 3 (terminal)", "python", "python3", keywords = "python3 pip"),
        app("Java (OpenJDK 21)", D, "utilities-terminal", "Java development kit (terminal)", "openjdk-21", "openjdk-21-jdk", keywords = "java jdk"),
        app("Go", D, "utilities-terminal", "The Go language (terminal)", "golang", keywords = "golang"),
        app("Rust", D, "utilities-terminal", "The Rust language (terminal)", "rust", "rustc", keywords = "cargo rustc"),
        app("Git", D, "utilities-terminal", "Version control (terminal)", "git", keywords = "github version control"),

        // ---------------- Android modding (most are terminal tools; Apktool also installs the apkmod helper) ----------------
        app("Apktool", AM, "apktool", "Decode an APK into smali code and readable resources, edit it, build it again. Adds the apkmod helper: decode, rebuild and sign in one command (terminal)", "apktool", keywords = "apk mod decompile smali recompile rebuild reverse engineering apkmod mt manager apk editor"),
        app("JADX decompiler", AM, "jadx-gui", "Turn an APK's or DEX file's code back into readable Java: a window to browse and search it (JADX GUI) and the jadx command", "jadx-x", null, null, "java decompiler apk dex jadx-gui source code reverse engineering"),
        app("APKEditor", AM, "apk-editor-studio", "Merge split APKs (.apks, .xapk, .apkm) into one installable APK; decode, build and protect resources (terminal)", "apkeditor", null, null, "split apk merge xapk apks apkm antisplit resources"),
        app("apksigner", AM, "seahorse", "Sign APKs with your own key and check who signed an APK (terminal)", "apksigner", keywords = "sign apk signature keystore v2 v3"),
        app("AAPT", AM, "android-sdk", "Read an APK's package name, version, permissions and icons: aapt dump badging (terminal)", "aapt", keywords = "apk info manifest badging aapt2 permissions"),
        app("Smali / baksmali", AM, "applications-development", "Assemble and disassemble Android DEX code (terminal)", null, "smali", keywords = "smali baksmali dex assembler"),
        app("dex2jar", AM, "sun-java", "Convert DEX files to JAR to open them in any Java decompiler (terminal)", "dex2jar", null, null, "dex jar convert d2j"),
        app("Procyon decompiler", AM, "java", "Java decompiler for JAR and class files, good with modern Java (terminal)", "procyon-decompiler", null, null, "java decompiler jar class"),
        app("D8 (DEX compiler)", AM, "android-studio", "Compile Java class files into Android DEX code, from the Android SDK (terminal)", "d8", null, null, "dex compile android sdk dx r8"),
        app("ADB and fastboot", AM, "android-file-transfer", "Android Debug Bridge and fastboot: install APKs, shell, logcat, flash partitions; connects to phones over Wi-Fi (wireless debugging) (terminal)", "android-tools", "android-sdk-platform-tools", "android-sdk-platform-tools", "adb fastboot platform tools logcat sideload flash wireless debugging"),
        app("scrcpy", AM, "kdeconnect", "Show and control an Android phone's screen on the desktop, over ADB", "scrcpy", keywords = "screen mirror control android adb"),
        app("apkeep", AM, "applications-utilities", "Download APKs from Google Play, APKPure, F-Droid and Huawei AppGallery (terminal)", "apkeep", null, null, "download apk play store apkpure fdroid"),
        app("Payload Dumper", AM, "firmware-manager", "Extract boot, system and vendor images from an OTA update's payload.bin (terminal)", "payload-dumper-go", null, null, "ota payload.bin firmware rom extract boot.img magisk"),
        app("mkbootimg / unpackbootimg", AM, "firmware-manager", "Unpack and repack boot.img: kernels, ramdisks, Magisk patching (terminal)", "mkbootimg", keywords = "boot.img kernel ramdisk magisk unpack repack rom"),
        app("EROFS tools", AM, "org.gnome.DiskUtility", "Extract and build EROFS system images of modern Android ROMs: extract.erofs, mkfs.erofs (terminal)", "erofs-utils", keywords = "erofs system image rom extract super.img"),
        app("Sparse image tools", AM, "gnome-disks", "simg2img and img2simg: convert Android sparse images (system.img, super.img) (terminal)", null, "android-sdk-libsparse-utils", keywords = "simg2img img2simg sparse system.img super.img rom"),
        app("Binwalk", AM, "utilities-system-monitor", "Find and extract files and file systems hidden in firmware images (terminal)", "binwalk", keywords = "firmware analysis extract rom"),
        app("radare2", AM, "utilities-terminal", "Reverse engineering framework: disassemble and patch native .so libraries (terminal)", "radare2", null, null, "disassembler native so lib arm64 patch reverse engineering r2"),
        app("Rizin", AM, "cutter", "Reverse engineering framework (radare2 fork): disassemble, debug and patch binaries (terminal)", "rizin", null, null, "disassembler native so arm64 patch reverse engineering"),
        app("Frida", AM, "utilities-terminal", "Hook and trace running Android apps (needs a rooted phone) (terminal)", "frida", null, null, "hook instrumentation trace root dynamic analysis"),
        app("Androguard", AM, "applications-development", "Analyze APKs from Python: permissions, code, call graphs (terminal)", null, "androguard", keywords = "apk analysis python static"),
        app("hexedit", AM, "okteta", "Edit any file byte by byte (terminal)", "hexedit", keywords = "hex binary patch"),
        app("7-Zip", AM, "accessories-archiver", "Open and make APK, XAPK, OBB, ZIP and 7z archives (terminal: 7z)", "7zip", keywords = "zip 7z apk xapk obb archive extract"),

        // ---------------- Science & education ----------------
        app("Stellarium", S, "stellarium", "Planetarium: the night sky in 3D", null, "stellarium", keywords = "astronomy stars sky"),
        app("KStars", S, "kstars", "Desktop planetarium", "kstars", keywords = "astronomy stars sky"),
        app("Marble", S, "marble", "Virtual globe and maps", "marble", keywords = "map globe earth"),
        app("GNU Octave", S, "octave", "Numerical computing, like MATLAB", "octave", keywords = "matlab math"),
        app("wxMaxima", S, "wxmaxima", "Computer algebra", "wxmaxima", keywords = "math algebra mathematica"),
        app("Qalculate!", S, "qalculate", "Powerful calculator with units", "qalculate-gtk", keywords = "calculator units"),
        app("GCompris", S, "gcompris-qt", "Learning games for children", null, "gcompris-qt", keywords = "kids education"),
        app("QGIS", S, "qgis", "Geographic information system", null, "qgis", keywords = "gis map"),

        // ---------------- Utilities ----------------
        app("KeePassXC", U, "keepassxc", "Password manager", "keepassxc", keywords = "password"),
        app("File Roller", U, "file-roller", "Open and make zip, tar and 7z archives", "file-roller", keywords = "zip rar 7z winrar archive"),
        app("Xarchiver", U, "xarchiver", "A light archive manager", "xarchiver", keywords = "zip rar archive"),
        app("Galculator", U, "galculator", "Scientific calculator", "galculator", keywords = "calculator"),
        app("GNOME Calculator", U, "gnome-calculator", "Calculator", "gnome-calculator", keywords = "calculator"),
        app("Task Manager", U, "org.xfce.taskmanager", "See and stop running programs", "xfce4-taskmanager", keywords = "task manager process"),
        app("Screenshooter", U, "org.xfce.screenshooter", "XFCE's screenshot tool", "xfce4-screenshooter", keywords = "screenshot"),
        app("CopyQ", U, "copyq", "Clipboard history", "copyq", keywords = "clipboard"),
        app("Character Map", U, "accessories-character-map", "Find and copy any symbol or emoji", "gucharmap", keywords = "emoji symbol unicode"),
        app("Font Viewer", U, "org.gnome.font-viewer", "Preview and install fonts", "gnome-font-viewer", keywords = "font"),
        app("Mousepad", U, "org.xfce.mousepad", "A simple text editor", "mousepad", keywords = "text editor notepad"),
        app("Tilix", U, "tilix", "Terminal with split panes", "tilix", keywords = "terminal"),
        app("Kitty", U, "kitty", "Fast GPU terminal", "kitty", keywords = "terminal"),
        app("GNOME Terminal", U, "gnome-terminal", "Terminal", "gnome-terminal", keywords = "terminal"),
        app("LXTerminal", U, "lxterminal", "A light terminal", "lxterminal", keywords = "terminal"),
        app("htop", U, "htop", "Interactive process viewer (terminal)", "htop", keywords = "process monitor"),
        app("btop", U, "utilities-system-monitor", "Beautiful resource monitor (terminal)", "btop", keywords = "process monitor"),
        app("ncdu", U, "utilities-terminal", "What takes up the space (terminal)", "ncdu", keywords = "disk usage"),
        app("Mesa demos", U, "utilities-system-monitor", "glxinfo and glxgears: test the graphics drivers", "mesa-demos", "mesa-utils", keywords = "gpu opengl test"),

        // ---------------- Games ----------------
        app("SuperTuxKart", GA, "supertuxkart", "3D kart racing, like Mario Kart", "supertuxkart", keywords = "racing kart"),
        app("0 A.D.", GA, "0ad", "Ancient-history real-time strategy, like Age of Empires", "0ad", keywords = "strategy rts age of empires"),
        app("OpenArena", GA, "openarena", "Fast arena first-person shooter, like Quake III", "openarena", keywords = "fps shooter quake"),
        app("Luanti (Minetest)", GA, "minetest", "Voxel sandbox, like Minecraft", "luanti", "luanti", "minetest", "minecraft sandbox voxel"),
        app("SuperTux", GA, "supertux", "Classic 2D jump'n'run, like Mario", "supertux", keywords = "platformer mario"),
        app("Extreme Tux Racer", GA, "etr", "Downhill sledding race", "extremetuxracer", keywords = "racing"),
        app("X-Moto", GA, "xmoto", "2D motocross physics game", "xmoto", keywords = "racing physics bike"),
        app("OpenTTD", GA, "openttd", "Transport tycoon simulation", "openttd", keywords = "simulation tycoon"),
        app("Widelands", GA, "widelands", "Settlers-style economy strategy", "widelands", keywords = "strategy settlers"),
        app("Freeciv", GA, "freeciv-client", "Turn-based empire building, like Civilization", "freeciv", "freeciv-client-gtk3", keywords = "civilization strategy"),
        app("Battle for Wesnoth", GA, "wesnoth", "Turn-based fantasy strategy", null, "wesnoth", keywords = "strategy fantasy"),
        app("Hedgewars", GA, "hedgewars", "Turn-based artillery, like Worms", "hedgewars", keywords = "worms artillery"),
        app("Neverball", GA, "neverball", "Tilt the floor to roll the ball", "neverball", keywords = "puzzle ball"),
        app("Pingus", GA, "pingus", "Save the penguins, like Lemmings", "pingus", keywords = "lemmings puzzle"),
        app("Chromium B.S.U.", GA, "chromium-bsu", "Fast arcade space shooter", "chromium-bsu", keywords = "shooter arcade"),
        app("Chocolate Doom", GA, "chocolate-doom", "The classic Doom engine (needs a WAD, e.g. Freedoom)", "chocolate-doom", keywords = "doom fps"),
        app("GNOME Chess", GA, "org.gnome.Chess", "Chess against the computer", "gnome-chess", keywords = "chess"),
        app("KPatience", GA, "kpat", "Solitaire card games", "kpat", keywords = "solitaire cards"),
        app("NetHack", GA, "utilities-terminal", "The classic dungeon crawler (terminal)", "nethack", "nethack-console", keywords = "roguelike rpg"),
        app("Red Eclipse", GA, "redeclipse", "Fast free arena shooter with parkour", "redeclipse", null, null, "fps shooter arena"),
        app("Lugaru", GA, "applications-games", "3D ninja rabbit fighting adventure", "lugaru", keywords = "action fighting 3d"),
        app("Trigger Rally", GA, "applications-games", "3D rally car racing", "trigger-rally", keywords = "racing rally car"),
        app("LinCity-NG", GA, "applications-games", "Build a city, like SimCity", "lincity-ng", keywords = "simcity city builder simulation"),
        app("FreedroidRPG", GA, "freedroidrpg", "Sci-fi action role-playing game", "freedroidrpg", keywords = "rpg diablo action"),
        app("Dungeon Crawl Stone Soup", GA, "crawl", "Deep, classic dungeon adventure", "crawl", keywords = "roguelike rpg dungeon"),
        app("Angband", GA, "utilities-terminal", "Classic dungeon crawler (terminal)", "angband", keywords = "roguelike rpg"),
        app("GNOME Sudoku", GA, "org.gnome.Sudoku", "Sudoku puzzles", "gnome-sudoku", keywords = "sudoku puzzle"),
        app("Mahjongg", GA, "org.gnome.Mahjongg", "Mahjong solitaire", "gnome-mahjongg", keywords = "mahjong puzzle"),
        app("KMines", GA, "kmines", "Minesweeper", "kmines", keywords = "minesweeper"),
        app("Tux Paint", GA, "tuxpaint", "Drawing for kids", "tuxpaint", keywords = "kids paint draw"),
        app("glmark2", GA, "utilities-system-monitor", "OpenGL benchmark: how fast is the GPU?", "glmark2", "glmark2-x11", "glmark2-x11", "benchmark gpu"),

        // ---------------- Emulators & retro ----------------
        app("PPSSPP", E, "ppsspp", "PlayStation Portable emulator", "ppsspp", null, null, "psp playstation emulator"),
        app("mGBA", E, "io.mgba.mGBA", "Game Boy Advance emulator", "mgba", "mgba-qt", keywords = "gba gameboy emulator"),
        app("MAME", E, "mame", "Arcade machine emulator", "mame", keywords = "arcade emulator"),
        app("RetroArch", E, "retroarch", "All-in-one emulator front end", null, "retroarch", keywords = "emulator nes snes"),
        app("Mupen64Plus", E, "mupen64plus", "Nintendo 64 emulator", null, "mupen64plus-qt", keywords = "n64 emulator"),
        app("ScummVM", E, "scummvm", "Play classic point-and-click adventures", "scummvm", keywords = "adventure lucasarts"),
        app("DOSBox", E, "dosbox", "Play old MS-DOS games", "dosbox", keywords = "dos games"),
        app("DOSBox-X", E, "dosbox-x", "DOS and Windows 3.x / 9x in one emulator", "dosbox-x", keywords = "dos windows 95 98"),

        // ---------------- Windows apps (Ai'sHub's own Linux) ----------------
        app("Wine (Hangover)", W, "wine", "Run Windows .exe programs: light apps and older games (x86 emulated with FEX and Box64). Opens .exe files from the file manager.", "hangover", null, null, "windows exe wine games box64 fex"),
        app("Winetricks", W, "winetricks", "Install Windows runtimes (DirectX, .NET, fonts) into Wine", "winetricks", null, null, "windows wine directx dotnet"),
        app("Boxedwine", W, "wine", "Old 32-bit Windows games and apps, fully emulated", "boxedwine", null, null, "windows 95 98 old games"),
        app("QEMU (PC emulator)", W, "qemu", "Run a whole PC system (e.g. Windows from an ISO you own). Very slow on a phone.", "qemu-system-x86-64", null, null, "virtual machine vm windows x86"),

        // ---------------- Web & cloud apps ----------------
        web("GeForce NOW (free tier)", ON, "geforcenow", "Free plan: 1-hour sessions (start again right away), a short ad and a queue first, 1080p. Plays free-to-play PC games (Fortnite, Warframe, Destiny 2…) and the games you claim free on Epic or Steam. Opens on the phone; not in every country.", "https://play.geforcenow.com", android = true, keywords = "cyberpunk assassin's creed steam epic cloud gaming pc games fortnite free", price = "Free (1-hour sessions, ads)"),
        web("Fortnite on Xbox Cloud", ON, "xbox", "Fortnite streamed free with a free Microsoft account: no Game Pass, 1-hour sessions. Opens on the phone; in the 29 countries Xbox Cloud Gaming serves.", "https://www.xbox.com/play", android = true, keywords = "fortnite xbox cloud gaming free", price = "Free (Fortnite)"),
        web("Epic Games free games", ON, "epic-games", "Epic gives away PC games every week, often big ones. Claim them for free and they stay yours forever; play them through GeForce NOW's free tier. Opens on the phone.", "https://store.epicgames.com/free-games", android = true, keywords = "free games epic giveaway assassin's creed gta", price = "Free"),
        web("Krunker", ON, "applications-games", "Fast first-person shooter in the browser, no install or account", "https://krunker.io", android = true, keywords = "fps shooter browser free", price = "Free"),
        web("Shell Shockers", ON, "applications-games", "Egg-themed multiplayer shooter in the browser", "https://shellshock.io", android = true, keywords = "fps shooter browser free", price = "Free"),
        web("Poki", ON, "applications-games", "Thousands of free browser games: racing, action, puzzles", "https://poki.com", android = true, keywords = "browser games free racing action", price = "Free"),
        web("CrazyGames", ON, "applications-games", "Thousands of free browser games, many in 3D", "https://www.crazygames.com", android = true, keywords = "browser games free 3d", price = "Free"),
        web("itch.io free games", ON, "itch", "Free indie games; many play right in the browser", "https://itch.io/games/free", android = true, keywords = "indie games free", price = "Free"),
        web("Lichess", ON, "chess", "Free chess online, no ads", "https://lichess.org", android = true, keywords = "chess free", price = "Free"),
        web("Xbox Cloud Gaming", ON, "xbox", "The whole Game Pass catalog streamed. Opens on the phone.", "https://www.xbox.com/play", android = true, keywords = "xbox game pass cloud gaming forza halo", price = "Paid subscription (Game Pass)"),
        web("Amazon Luna", ON, "applications-games", "Cloud gaming with the Ubisoft+ channel (Assassin's Creed and more). Opens on the phone.", "https://luna.amazon.com", android = true, keywords = "ubisoft assassin's creed cloud gaming", price = "Paid subscription"),
        web("Boosteroid", ON, "applications-games", "Cloud gaming for PC games you own. Opens on the phone.", "https://cloud.boosteroid.com", android = true, keywords = "cloud gaming cyberpunk", price = "Paid subscription"),
        web("Canva", C, "applications-graphics", "Easy designs: posts, posters, presentations", "https://www.canva.com", keywords = "design poster", menu = "Graphics;"),
        web("Microsoft 365", C, "ms-office", "Word, Excel and PowerPoint online", "https://www.office.com", keywords = "word excel powerpoint office microsoft", menu = "Office;"),
        web("Google Docs", C, "google-docs", "Documents, sheets and slides online", "https://docs.google.com", keywords = "docs sheets slides google", menu = "Office;"),
        web("VS Code for the Web", C, "vscode", "Visual Studio Code in the browser", "https://vscode.dev", keywords = "vscode code editor", menu = "Development;"),
        web("draw.io", C, "drawio", "Diagrams and flowcharts", "https://app.diagrams.net", keywords = "diagram visio flowchart", menu = "Graphics;"),
        web("Excalidraw", C, "excalidraw", "Hand-drawn style whiteboard", "https://excalidraw.com", keywords = "whiteboard sketch", menu = "Graphics;"),
        web("Spotify", C, "spotify", "Music streaming", "https://open.spotify.com", keywords = "music", menu = "AudioVideo;"),
        web("YouTube", C, "youtube", "Videos", "https://www.youtube.com", keywords = "video", menu = "AudioVideo;"),
        web("WhatsApp Web", C, "whatsapp", "WhatsApp on the desktop", "https://web.whatsapp.com", keywords = "chat messenger", menu = "Network;Chat;"),
        web("Discord", C, "discord", "Voice and text chat", "https://discord.com/app", keywords = "chat voice gaming", menu = "Network;Chat;")
    )

    /** What people look for that only runs on Windows / big PCs, and what to use here instead. */
    val ALTERNATIVES: List<Alternative> = listOf(
        Alternative(
            listOf("cyberpunk", "assassin", "free games", "free game", "game", "games", "gta", "grand theft", "call of duty", "valorant", "fortnite", "elden", "red dead", "witcher", "fifa", "ea fc", "pubg", "apex", "counter", "cs2", "far cry", "battlefield", "forza", "halo", "spider-man", "god of war", "starfield", "steam"),
            "Big PC games can't run on the phone's Linux",
            "Games like Cyberpunk 2077 and Assassin's Creed are paid Windows games for x86 PCs with a large graphics card. A phone's Linux has neither, so no store can install them here. Free ways to play: GeForce NOW's free tier streams free-to-play PC games and the games Epic gives away every week (claim them, they stay yours), Fortnite is free on Xbox Cloud, browser shooters like Krunker need nothing, and the Linux games below are free and offline.",
            listOf("GeForce NOW (free tier)", "Epic Games free games", "Fortnite on Xbox Cloud", "Krunker", "Red Eclipse", "SuperTuxKart", "0 A.D.", "OpenArena")
        ),
        Alternative(
            listOf("photoshop", "lightroom", "illustrator", "adobe", "premiere", "after effects", "coreldraw", "indesign", "paint.net", "figma", "substance", "acrobat", "animate"),
            "Adobe apps are Windows and macOS only",
            "Photoshop, Lightroom, Illustrator, Premiere and After Effects are paid Adobe apps for Windows and macOS. They are not sold for Linux and don't run on a phone. Ai'sHub's own apps do the same jobs for free, and Ai'sHub Photo opens PSD files. They run in Debian, Kali or Ubuntu.",
            listOf("Ai'sHub Photo", "Ai'sHub Light", "Ai'sHub Vector", "Ai'sHub Film", "Ai'sHub Effects", "Ai'sHub Design", "Ai'sHub Fig", "Ai'sHub PDF", "Krita")
        ),
        Alternative(
            listOf("ms office", "microsoft office", "word", "excel", "powerpoint", "outlook", "onenote", "visio"),
            "Microsoft Office",
            "Microsoft Office is for Windows and macOS. Ai'sHub Word, Sheets and Slides open Word, Excel and PowerPoint files (in Debian, Kali or Ubuntu), and Microsoft 365 works in the browser.",
            listOf("Ai'sHub Word", "Ai'sHub Sheets", "Ai'sHub Slides", "Ai'sHub PDF", "Microsoft 365", "Google Docs", "Thunderbird", "draw.io")
        ),
        Alternative(
            listOf("autocad", "solidworks", "fusion", "sketchup", "maya", "3ds max", "cinema 4d", "c4d", "zbrush"),
            "3D and CAD",
            "These are paid Windows programs. Ai'sHub CAD opens DWG and DXF drawings, Blender and FreeCAD do 3D, and Ai'sHub Texture and Material make 3D textures; they run in Debian, Kali or Ubuntu (install one in Linux distributions first).",
            listOf("Ai'sHub CAD", "Blender", "FreeCAD", "Ai'sHub Texture", "Ai'sHub Material", "OpenSCAD")
        ),
        Alternative(
            listOf("fl studio", "ableton", "cubase", "logic pro", "pro tools", "audacity", "daw"),
            "Music production",
            "These are paid Windows / macOS studios. Ai'sHub Sound is a free studio for recording, editing and mixing audio and MIDI (in Debian, Kali or Ubuntu).",
            listOf("Ai'sHub Sound", "Mixxx", "MuseScore")
        ),
        Alternative(
            listOf("mt manager", "apk editor", "apk editor pro", "lucky patcher", "apk easy tool", "apktool m", "np manager", "mod apk", "modding", "apk mod", "jadx", "decompile"),
            "Android modding",
            "MT Manager, NP Manager and APK Editor are Android apps. On the desktop the same work is done with Apktool (decode, edit, rebuild), JADX (read the code), APKEditor (merge split APKs) and apksigner. The apkmod helper that comes with Apktool does it in one step: apkmod d app.apk, edit, apkmod b app. Only modify apps you have the right to.",
            listOf("Apktool", "JADX decompiler", "APKEditor", "apksigner", "AAPT", "ADB and fastboot", "Payload Dumper")
        ),
        Alternative(
            listOf("exe", "windows", ".exe", "notepad++", "winrar", "windows app"),
            "Windows programs",
            "Wine (Hangover) runs many light Windows programs and older games in Ai'sHub's own Linux; big modern apps and games usually don't work.",
            listOf("Wine (Hangover)", "Winetricks", "Boxedwine", "File Roller", "Remmina")
        )
    )

    fun named(name: String): App? = APPS.firstOrNull { it.name == name }

    /** The alternatives that answer [query] (e.g. "photoshop", "cyberpunk 2077"). */
    fun alternativesFor(query: String): List<Alternative> {
        val q = query.trim().lowercase()
        if (q.length < 3) return emptyList()
        return ALTERNATIVES.filter { alt ->
            alt.keywords.any { k ->
                // whole words ("word" is not in "password"), or the start of a longer name while typing ("photosh")
                Regex("(^|[^a-z0-9])" + Regex.escape(k) + "($|[^a-z0-9])").containsMatchIn(q) || (q.length >= 4 && k.length > q.length && k.startsWith(q))
            }
        }
    }
}
