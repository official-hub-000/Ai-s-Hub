package com.aishub.data.x11

/**
 * The Linux App Store's featured apps: their package in each place the store installs to (null: not offered there),
 * and their icon in the Papirus icon theme (loaded from its repository through jsDelivr and cached).
 * termux: AiShub's own Linux environment (Termux's x11 / tur repositories); debian: Debian and Kali; ubuntu: the Ubuntu
 * chroot and the Ubuntu distribution (Ubuntu ships Firefox, Chromium and Thunderbird only as snaps, which can't run here).
 */
object LinuxAppCatalog {
    enum class Category(val label: String) {
        INTERNET("Internet"), OFFICE("Office"), GRAPHICS("Graphics"), MEDIA("Sound & video"),
        DEVELOPMENT("Development"), UTILITIES("Utilities"), GAMES("Games")
    }

    data class App(
        val name: String,
        val category: Category,
        val icon: String,
        val description: String,
        val termux: String?,
        val debian: String?,
        val ubuntu: String?
    )

    private const val PAPIRUS = "https://cdn.jsdelivr.net/gh/PapirusDevelopmentTeam/papirus-icon-theme@master/Papirus/64x64/apps/"

    /** The icon [name] (an Icon= value of a launcher, or a path) as a Papirus picture URL. */
    fun iconUrl(name: String): String? {
        val base = name.substringAfterLast('/').removeSuffix(".png").removeSuffix(".svg").removeSuffix(".xpm").trim()
        if (base.isEmpty() || !Regex("[A-Za-z0-9._+-]+").matches(base)) return null
        return "$PAPIRUS$base.svg"
    }

    val APPS: List<App> = listOf(
        App("Firefox", Category.INTERNET, "firefox", "Fast, private web browser from Mozilla", "firefox", "firefox-esr", null),
        App("Chromium", Category.INTERNET, "chromium", "The open-source browser behind Google Chrome", "chromium", "chromium", null),
        App("Thunderbird", Category.INTERNET, "thunderbird", "Email, calendar and news", "thunderbird", "thunderbird", null),
        App("Telegram", Category.INTERNET, "telegram", "Telegram's desktop messenger", "telegram-desktop", "telegram-desktop", "telegram-desktop"),
        App("qBittorrent", Category.INTERNET, "qbittorrent", "Torrent downloads", "qbittorrent", "qbittorrent", "qbittorrent"),
        App("Pidgin", Category.INTERNET, "pidgin", "Chat on many networks at once", "pidgin", "pidgin", "pidgin"),

        App("LibreOffice", Category.OFFICE, "libreoffice-startcenter", "Documents, spreadsheets and presentations", "libreoffice", "libreoffice", "libreoffice"),
        App("AbiWord", Category.OFFICE, "abiword", "A light word processor", "abiword", "abiword", "abiword"),
        App("Gnumeric", Category.OFFICE, "gnumeric", "A light spreadsheet", "gnumeric", "gnumeric", "gnumeric"),
        App("Evince", Category.OFFICE, "evince", "PDF and document viewer", "evince", "evince", "evince"),
        App("Okular", Category.OFFICE, "okular", "KDE's document viewer with notes", "okular", "okular", "okular"),
        App("Xournal++", Category.OFFICE, "xournalpp", "Handwritten notes and PDF annotation", "xournalpp", "xournalpp", "xournalpp"),

        App("GIMP", Category.GRAPHICS, "gimp", "Photo editing and image painting", "gimp", "gimp", "gimp"),
        App("Inkscape", Category.GRAPHICS, "inkscape", "Vector drawing (SVG)", "inkscape", "inkscape", "inkscape"),
        App("Krita", Category.GRAPHICS, "krita", "Digital painting", "krita", "krita", "krita"),
        App("Darktable", Category.GRAPHICS, "darktable", "RAW photo workflow", "darktable", "darktable", "darktable"),
        App("Ristretto", Category.GRAPHICS, "ristretto", "A quick image viewer", "ristretto", "ristretto", "ristretto"),

        App("VLC", Category.MEDIA, "vlc", "Plays almost every video and audio file", "vlc-qt", "vlc", "vlc"),
        App("mpv", Category.MEDIA, "mpv", "A minimal, fast media player", "mpv", "mpv", "mpv"),
        App("Audacious", Category.MEDIA, "audacious", "A light music player", "audacious", "audacious", "audacious"),
        App("Audacity", Category.MEDIA, "audacity", "Record and edit audio", "audacity", "audacity", "audacity"),
        App("Kdenlive", Category.MEDIA, "kdenlive", "Video editor", "kdenlive", "kdenlive", "kdenlive"),
        App("OBS Studio", Category.MEDIA, "obs", "Screen recording and streaming", "obs-studio", "obs-studio", "obs-studio"),

        App("Code - OSS", Category.DEVELOPMENT, "code-oss", "The open-source build of Visual Studio Code", "code-oss", null, null),
        App("Geany", Category.DEVELOPMENT, "geany", "A small, fast IDE", "geany", "geany", "geany"),
        App("Thonny", Category.DEVELOPMENT, "thonny", "Python IDE for beginners", "thonny", "thonny", "thonny"),
        App("Kate", Category.DEVELOPMENT, "kate", "KDE's advanced text editor", "kate", "kate", "kate"),
        App("DBeaver", Category.DEVELOPMENT, "dbeaver", "Database manager", "dbeaver", null, null),
        App("Wireshark", Category.DEVELOPMENT, "wireshark", "Network traffic analyzer", "wireshark-qt", "wireshark", "wireshark"),

        App("KeePassXC", Category.UTILITIES, "keepassxc", "Password manager", "keepassxc", "keepassxc", "keepassxc"),
        App("File Roller", Category.UTILITIES, "file-roller", "Open and make zip, tar and 7z archives", "file-roller", "file-roller", "file-roller"),
        App("Galculator", Category.UTILITIES, "galculator", "Scientific calculator", "galculator", "galculator", "galculator"),
        App("Task Manager", Category.UTILITIES, "org.xfce.taskmanager", "See and stop running programs", "xfce4-taskmanager", "xfce4-taskmanager", "xfce4-taskmanager"),
        App("Mousepad", Category.UTILITIES, "org.xfce.mousepad", "A simple text editor", "mousepad", "mousepad", "mousepad"),
        App("htop", Category.UTILITIES, "htop", "Interactive process viewer (terminal)", "htop", "htop", "htop"),
        App("Mesa demos", Category.UTILITIES, "utilities-system-monitor", "glxinfo and glxgears: test the graphics drivers", "mesa-demos", "mesa-utils", "mesa-utils"),

        App("SuperTux", Category.GAMES, "supertux", "Classic 2D jump'n'run", "supertux", "supertux", "supertux"),
        App("OpenTTD", Category.GAMES, "openttd", "Transport tycoon simulation", "openttd", "openttd", "openttd"),
        App("Luanti", Category.GAMES, "minetest", "Open-source voxel game engine (Minetest)", "luanti", "minetest", "minetest"),
        App("glmark2", Category.GAMES, "utilities-system-monitor", "OpenGL benchmark: how fast is the GPU?", "glmark2", "glmark2-x11", "glmark2-x11")
    )
}
