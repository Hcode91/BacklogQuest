package com.backlogquest.app.data

/**
 * What each emulator plays. Used in the Emulators tab to show the systems under each emulator,
 * and to spot emulators on this phone by their app name or package.
 */
object EmuSystems {
    class Info(
        val key: String,
        /** App names it goes by (compared ignoring case, spaces and symbols). */
        val names: List<String>,
        /** Package name starts it can have. */
        val pkgs: List<String>,
        /** One line: the systems it plays. */
        val summary: String,
        /** The detail: models, boards and versions, one line each. */
        val details: List<String> = emptyList(),
        /** True when the app couldn't be confirmed and the systems are a best guess. */
        val unsure: Boolean = false,
    )

    val all: List<Info> = listOf(
        // Multi-system
        Info(
            "retroarch", listOf("RetroArch", "RetroArch Plus", "RetroArch AArch64"), listOf("com.retroarch"),
            "Many systems through downloadable cores",
            listOf(
                "A frontend: each system needs its core, from Online Updater → Core Downloader.",
                "Play Store build: up to 50 cores. RetroArch Plus (Android 8+): up to 127.",
                "Nintendo: NES, Famicom Disk System (Mesen, Nestopia, FCEUmm), SNES (Snes9x, bsnes), Game Boy / Color (Gambatte, SameBoy), GBA (mGBA, gpSP), Virtual Boy (Beetle VB), Pokémon Mini, N64 (Mupen64Plus-Next, ParaLLEl), DS (melonDS DS, DeSmuME)",
                "Sega: SG-1000, Master System, Game Gear, Mega Drive / Genesis, Mega-CD, 32X (Genesis Plus GX, PicoDrive), Saturn (Beetle Saturn, Yabause), Dreamcast / NAOMI (Flycast)",
                "Sony: PlayStation (SwanStation, Beetle PSX, PCSX ReARMed), PSP (PPSSPP)",
                "Atari: 2600 (Stella), 5200, 7800 (ProSystem), Lynx (Handy, Beetle Lynx), Jaguar (Virtual Jaguar)",
                "NEC: PC Engine / TurboGrafx-16, PC Engine CD, SuperGrafx (Beetle PCE), PC-FX",
                "SNK: Neo Geo Pocket / Color (RACE, Beetle NGP), Neo Geo AES / MVS (FinalBurn Neo)",
                "Arcade: MAME (several versions), FinalBurn Neo (CPS1, CPS2, CPS3, Neo Geo and more)",
                "Others: 3DO (Opera), ColecoVision, Intellivision (FreeIntv), Vectrex (vecx), WonderSwan / Color (Beetle Cygne), Watara Supervision, Arcadia 2001 / Interton VC 4000 (AmiArcadia)",
                "Computers: Commodore 64 / VIC-20 / C128 (VICE), Amiga (PUAE), ZX Spectrum (Fuse), Amstrad CPC (Caprice32, CrocoDS), MSX (blueMSX, fMSX), Atari ST (Hatari), DOS (DOSBox Pure), Apple II (AppleWin)",
                "Game engines: Doom (PrBoom), Quake (TyrQuake), ScummVM adventure games",
            ),
        ),
        Info(
            "eka2l1", listOf("EKA2L1"), listOf("com.github.eka2l1"),
            "Nokia N-Gage and Symbian phones (S60v1, S60v3, S60v5)",
            listOf(
                "N-Gage and N-Gage QD (2003) games, through its S60v1 support",
                "S60v1 phones, such as the Nokia 7650",
                "S60v3 phones, such as the N95 and E50, including N-Gage 2.0 games (these don't run on the original N-Gage)",
                "S60v5 touchscreen phones, such as the 5800 XpressMusic",
                "Java (J2ME) games, on S60v1 devices only (J2ME Loader is better for these)",
                "Needs the system files for each phone you emulate.",
            ),
        ),
        Info(
            "86box", listOf("PocketFloppy", "86BoxDroid", "86Box"), listOf("com.hcode91.pocketfloppy", "com.hcode91.boxdroid"),
            "Old IBM-compatible PCs, 8088 to Pentium II (DOS, Windows 3.x, 95, 98)",
            listOf(
                "8088: IBM PC (1981, 1982), IBM PCjr, IBM XT (early DOS games)",
                "286: IBM AT, IBM PS/1 model 2011, IBM PS/2 model 30-286, Compaq Portable II and III, Amstrad PC5286",
                "386 and 486: late DOS and Windows 3.1 games",
                "Pentium, Pentium MMX, Pentium Pro, Pentium II and Celeron (Mendocino): Windows 95/98 games",
                "Speeds 4.77 to 733 MHz; clone CPUs from AMD, Cyrix, IDT, VIA, ST and ALi",
                "On a phone, 486 and early Pentium machines are the realistic limit.",
            ),
        ),
        Info(
            "qemu", listOf("QEMU", "QEMU-Android", "Limbo", "Limbo PC Emulator"), emptyList(),
            "Whole computers and operating systems (x86 PCs, ARM, PowerPC, SPARC)",
            listOf(
                "x86 / x86-64: DOS, Windows and Linux PCs",
                "ARM: Linux boards such as the Raspberry Pi",
                "PowerPC: PReP and Power Macintosh (old Macs)",
                "SPARC: Sun workstations",
                "Also MIPS, RISC-V and others, if your build includes them.",
            ),
        ),
        Info(
            "flycast", listOf("Flycast"), listOf("com.flycast.emulator"),
            "Sega Dreamcast, NAOMI, NAOMI 2, Atomiswave, System SP",
            listOf(
                "Dreamcast (home console)",
                "Sega NAOMI (Dreamcast-based arcade board)",
                "Sega NAOMI 2 (its more powerful successor)",
                "Sammy Atomiswave (Dreamcast-based arcade board)",
                "Sega System SP (later arcade board)",
                "BIOS optional for Dreamcast, required for NAOMI, NAOMI 2 and Atomiswave. Multiboard NAOMI games mostly don't boot.",
            ),
        ),
        Info(
            "droidarcadia", listOf("DroidArcadia"), listOf("com.amigan.droidarcadia"),
            "Emerson Arcadia 2001, Interton VC 4000, Elektor TV Games Computer",
            listOf(
                "Emerson Arcadia 2001 family (c. 1982), sold as Bandai, Grandstand, Intervision, Leisure-Vision, Leonardo, MPT-03, Palladium, Poppy, Tele-Fever and more",
                "Interton VC 4000 family (c. 1978), sold as Acetronic, Hanimex, Prinztronic, Rowtron, Voltmace, Waddingtons and more",
                "Elektor TV Games Computer (1979)",
                "The desktop version also runs Zaccaria and Malzak arcade games and Pong consoles; the Android version may not.",
            ),
        ),
        Info(
            "winuae", listOf("WinUAE", "UAE4Droid", "Uae4arm"), emptyList(),
            "Commodore Amiga computers, CD32 and CDTV",
            listOf(
                "Amiga 1000, 500, 500+, 600 (OCS/ECS: most classic games)",
                "Amiga 1200, 4000 (AGA: later games)",
                "Amiga 3000",
                "CD32 and CDTV (Amiga-based CD consoles)",
                "Needs the Kickstart ROM for each model.",
            ),
        ),
        Info(
            "applewin", listOf("AppleWinDroid", "AppleWin"), emptyList(),
            "Apple II, II+, IIe and Enhanced IIe",
            listOf(
                "Apple ][ (original) and ][+",
                "Apple //e and Enhanced //e",
                "Clones: Pravets (Bulgaria), TK3000 (Brazil), Base 64",
                "Not supported: //c, //c+, Laser 128, Apple IIgs",
            ),
        ),
        // Two systems
        Info(
            "dolphin", listOf("Dolphin", "Dolphin Emulator", "Dolphin MMJR", "MMJR2"), listOf("org.dolphinemu"),
            "Nintendo GameCube and Wii",
            listOf("GameCube", "Wii, including WiiWare and Wii Virtual Console"),
        ),
        Info(
            "melonds", listOf("melonDS"), listOf("me.magnum.melonds"),
            "Nintendo DS (and DSi, experimental)",
            listOf("Nintendo DS", "Nintendo DSi (experimental)"),
        ),
        Info(
            "deltatouch", listOf("Delta Touch"), listOf("com.opentouchgaming.deltatouch"),
            "Doom-engine PC games",
            listOf("Doom, Doom II, Final Doom", "Heretic, Hexen, Strife, Chex Quest", "Mods (WADs) for these"),
        ),
        // PC games
        Info(
            "droiddeck", listOf("DroidDeck"), listOf("com.droiddeck"),
            "Steam / Windows PC games",
            listOf("Runs Valve's ARM64 Steam client on the phone (no streaming)", "Windows games through Proton and FEX"),
        ),
        Info("gamehub", listOf("GameHub", "GameHub Lite"), emptyList(), "Windows PC games (Wine-based)"),
        Info("gamenative", listOf("GameNative", "PocketRig"), listOf("app.gamenative", "com.hcode91.pocketrig"), "Steam, Epic and GOG PC games (Wine-based)"),
        Info("geforcenow", listOf("GeForce NOW"), listOf("com.nvidia.geforcenow"), "PC games streamed from NVIDIA's cloud"),
        Info("winlator", listOf("Winlator"), listOf("com.winlator"), "Windows PC games (Wine-based)"),
        // One system
        Info("eden", listOf("Eden", "Eden Nightly"), listOf("dev.eden", "dev.legacy.eden"), "Nintendo Switch"),
        Info("yuzu", listOf("yuzu", "yuzu Early Access"), listOf("org.yuzu.yuzu_emu"), "Nintendo Switch"),
        Info("kenji", listOf("Kenji-NX", "KenjiNX"), listOf("org.kenjinx"), "Nintendo Switch"),
        Info("azahar", listOf("Azahar", "Lime3DS", "Citra"), listOf("org.azahar_emu", "io.github.lime3ds", "io.github.azaharplus", "org.citra"), "Nintendo 3DS"),
        Info("cemu", listOf("Cemu"), listOf("info.cemu"), "Nintendo Wii U"),
        Info("m64", listOf("M64Plus FZ", "M64Plus FZ Pro", "Mupen64Plus FZ"), listOf("org.mupen64plusae"), "Nintendo 64"),
        Info("duckstation", listOf("DuckStation"), listOf("com.github.stenzek.duckstation"), "Sony PlayStation (PS1)"),
        Info("nethersx2", listOf("NetherSX2", "AetherSX2", "ARMSX2"), listOf("xyz.aethersx2"), "Sony PlayStation 2"),
        Info("ppsspp", listOf("PPSSPP", "PPSSPP Gold"), listOf("org.ppsspp"), "Sony PSP"),
        Info("vita3k", listOf("Vita3K"), listOf("org.vita3k"), "Sony PS Vita"),
        Info(
            "rpcsx", listOf("RPCSX", "RPCSX UI", "RPCS3"), listOf("net.rpcsx"),
            "Sony PlayStation 3 (experimental)",
            listOf("Most PS3 games aren't playable on phones yet.", "Needs the PS3 firmware file (PS3UPDAT.PUP) from Sony."),
        ),
        Info(
            "armsx3", listOf("ARMSX3"), listOf("com.armsx3"),
            "Sony PlayStation 3 (experimental)",
            listOf("Based on RPCS3, from the ARMSX2 team.", "Needs the PS3 firmware file (PS3UPDAT.PUP) from Sony."),
        ),
        Info(
            "bachatas4", listOf("BachataS4", "Bachata S4", "Bachata S4+"), listOf("com.bachatas4"),
            "Sony PlayStation 4 (experimental)",
            listOf("Based on shadPS4."),
        ),
        Info(
            "duskfern", listOf("Duskfern"), listOf("com.hcode91.duskfern"),
            "Sony PlayStation 4 (experimental)",
            listOf("Based on shadPS4.", "Needs a Turnip driver on Snapdragon phones."),
        ),
        Info("xendroid", listOf("XenDroid"), listOf("xendroid"), "Microsoft Xbox 360 (experimental)", listOf("Based on Xenia Edge.")),
        Info(
            "bracken360", listOf("Bracken360"), listOf("com.hcode91.bracken360"),
            "Microsoft Xbox 360 and Xbox Live Indie Games (experimental)",
            listOf("Based on Xendroid+ and Xenia Edge.", "Indie games (XNA) need the console's XNA launcher and its title update, added once in the app."),
        ),
        Info("j2me", listOf("J2ME Loader"), listOf("ru.playsoftware.j2meloader"), "Java (J2ME) phone games"),
        Info(
            "pocketouya", listOf("PocketRelic", "PocketMicro", "PocketOuya"), listOf("com.hcode91.pocketrelic", "com.hcode91.pocketmicro"),
            "Ouya games and Windows Phone games",
            listOf(
                "Ouya: converts a game's original .apk so it installs and runs on modern Android.",
                "Windows Phone: runs games through its built-in runtime.",
            ),
        ),
        // Your own emulators.
        Info(
            "pocketplug", listOf("PocketPlug"), listOf("com.hcode91.pocketplug"),
            "Plug-and-play TV games, LCD games, chess computers and vintage computers",
            listOf(
                "Plug-and-play: Retro Dance Mat, 168-in-1 and 36-in-1 Game Phone Cases, 240-in-1 Mini Arcade, A6Plus Mini Arcade, 265-in-1 and 500-in-1 handhelds, Mini Arcade Console 10-in-1, AtGames 20 Master System & Game Gear Classics, AtGames 40 Bonus Games in 1, Millennium Arcade Genius, Joystick88, Atari Flashback, Air-Blaster Joystick, Backyard Baseball & Soccer, Bandai Zunou Family Mattore, Bandai Keroro Dotabata Daikessen, Bandai Naruto Ninja Taikan, Bandai Onmyou Taisenki, Bandai Punch Battle, Bandai Ongeki Battle, Bandai Issho ni Henshin!, Bandai Tamagotchi School Senshuken, Bandai Narikiri Fight, Bandai Mission Start (Boukenger), Bandai Fire Crisis (Blue Dragon), Bandai Miracle Parade, Bandai Gekiwaza Shuutoku (Gekiranger), Bandai Daikaijuu Battle (Ultra), Bandai Survival Fight (Ryuki), TV Games Baseball (sensor bat), Pet Rescue TV Game, Motion Gear: Night City Fighter, Bassmate Computer, Bingo Bear, BBC Bridge Companion, Bandai Burger Time, Crazy Climber, Dokodemo Dorayaki Doraemon, System Control Car: Cheetah, Sega Advanced Pico Beena, Beijue 220-in-1 Handheld, Basic Fun Pac-Man / Ms. Pac-Man / Galaga / Dig Dug / Spy Hunter / Tetris Mini Arcades, Bandai Frisky Tom, Bandai Galaxian, Bandai Gunfighter, Big Trak, Big Board / Big Board II / MK-82 / Moj mikro / Xerox 820 CP/M computers, Bistro Kids, Bit90, BitGraph, BittBoy, Elektronika BK-0010 / 0010.01 / 0011 / 0011M, BornKid 218-in-1, Bandai Karaoke Ranking Party, BaoBaoLong 339-in-1, Entex Blast It, Coleco Ms. Pac-Man, Conic Electronic Multisport, Conic Electronic Basketball, Conic Electronic Football, Conic Electronic Football II, Parker Brothers Code Name: Sector, Milton Bradley Comp IV, Character Options Who Wants to Be a Millionaire?, AtGames ColecoVision Flashback, Tandy-12 Computerized Arcade, Tiger Copy Cat, Tiger Ditto, The Dimension calculator, Dance 2000 / Hot 2000 TV Dancing Carpet, Denver GMP-270CMK2 (200 games), VTech Dora TV Adventure Globe and Dora TV Explorer Phone, VideoJet Pocket Dream Console (Dora l'exploratrice), Sudoku: Do You Sudoku?, Digital Pocket Hand Held System (models 8213, 8630, 8633 and 8661), Disney Game It! (Classic Pals and Princess Pals), Power Rangers Dino Thunder - Thunder Action, Let's! TV Play Digital Monster Battle Junction, Coleco Pac-Man, Coleco Electronic Quarterback, Lakeside Computer Perfection, Nintendo Computer Mah-jong Yakuman, Conny TV Virtual Tennis, Conny / SDW Games Virtual Ping Pong, Conny / Big Ben TV Virtual Fighter, TimeTop City Patrolman, Castle Toy Einstein and Name That Tune, Dream Cube Cute Pet Park, Defender M2500P 120-in-1, Lexibook Cyber Arcade TV (Ferrari and Barbie), D12 Power 416-in-1, My Arcade Gamer V (DGUN-2573), Gamer Mini (DGUN-2953) and Portable Gaming System (DGUN-2561), Denver GMP-240C, D9 500 in 1, Subor D-555 dance mat, dance mats (Venom Mix Party 3, Double Dance Mania Techno Light / Mega 12 / Supreme, Dance Dance Party Mix, Dance Dance Revolution Disney Mix, Family Mat and Strawberry Shortcake), Decathlon, DataMan, AT&T Blit, Bambino Knock-Em Out Boxing, Kick The Goal Soccer and Safari, Hitachi Basic Master Jr. / Level 3 / Mark II / Mark 5, BOB-85, BornKid 100-in-1, Applied Concepts Boris and Boris Diplomat, Bandai Pengo, Mattel Brain Baffler, Fidelity Bridge Bidder, Bridge Challenger and Bridge Challenger III, Advanced and Voice Bridge Challenger, MGA Bratz Life, E-Star Brick Game 96-in-1, Frael Bruc 100-1 / 100-2, Milton Bradley Electronic Battleship, Bandai Ultraman Monster Battle, Mephisto Blitz- und Problemlösungs-Modul, BT Merlin M2105, Busicom 141-PF, Bandai Zaxxon, Excalibur Carl Edwards 99, Excalibur Carl Edwards' Chase for Glory, Coleco Donkey Kong, Coleco Frogger, Coleco Galaxian, Code Lyoko 25-in-1, Benesse Challenge Gear, Chromatronics Chroma-Chime, NEC PC-9801, NEC PC-9821, Fujitsu FM TOWNS, Commodore 64 Direct-to-TV, Classic Max Pocket Mx-10, Classic Max Pocket PCMX11, LeapFrog ClickStart, Takara Tomy Chiikawa Camera de Ya-!!, dreamGEAR Plug 'N' Play 25-in-1, 30-in-1 and 50-in-1 (DGUN-806, 851, 853), dreamGEAR Wireless Motion Control (DGUN-2500), My Arcade Retro Micro Controller (DGUN-2869) and 220 Game Retro Controller (DGUN-2959), Hasbro Dream Life, Dream Life Superstar and Designer's World, Disney Princess Dress Mania TV, Kenshin Dragon Quest, Drum Super Star, Turbo GT 50-in-1, Duel Masters: Duel Station, DVTech Nimbus 176-in-1, EA Sports Classics (NHL 95 & FIFA Soccer 96), Epoch Excite Ping Pong (four games), Excite Boxing, Excite Stadium DX (two), Excite Fishing (two) Card Scan! Excite Stage, Excite Golf, Hamtaro (two), mini-moni. (three), Gururin World, Hello Kitty AIUEO Zukan, mail*cot, TV Mahjong, Excite Stadium, Excite Striker, Excite Tennis, Quiz Ketteiban, Super Dash Ball, Ryo Ishikawa Excite Golf, Hello Kitty Piano PC, Sasuke (two), Pooh ABC AIUEO Zukan, Minna no Tetris, Tennis x Fitness and Tokyo Friend Park II (three), Entex Electronic Soccer, Space Battle, Stargate and Turtles, Tomy evio, Kenshinkeikaku TV, Soukai Golf Champ, Marimba Tengoku, Dragon Ball Z Scouter Battle and Dragon Ball Z x One Piece Battle Taikan, Fuwatcho Uncho Fuwa Fuwa, Fix It Felix Jr. Mini Arcade, Ideal Flash, FC Pocket 600 in 1, Finger Dancing, Tiger Finger Bowl, Epoch TV Globe, Rilu Rilu Fairilu Camera, Fonas 2 Player Baseball and 3 in 1, F5 620-in-1, Family Pocket 638-in-1, FC Compact 88-in-1 and Excite Sports 48-in-1, Bandai Dragon Ball Z: Battle Taikan Kamehameha (two)",
                "Advance Bright TV games: 4 Player System, Pinball, Super Ping Pong, Mini Joystick 80-in-1, Joystick 14-in-1, Wireless Tennis, Kick Boxing; Millennium Arcade 3D 15-in-1",
                "Handhelds: GamePark GP32 (set gp32), Game Boy, Game Boy Color and Game Boy Advance (sets gameboy, gbcolor and gba, optional; with RetroAchievements), Epoch Game Pocket Computer (set gamepock), Tiger Game.com (set gamecom), Arduboy and Arduboy FX (sets arduboy and arduboyfx, add the game's name after a slash, e.g. arduboyfx/Ardynia; with RetroAchievements); Gizmondo games (set gizgame, add the game name after a slash, e.g. gizgame/Agaju); Tapwave Zodiac (set zodiac: Palm OS with games from its SD card); Palm m515, Palm IIIc, Palm Vx and Palm III (sets palmm515, palmiiic, palmvx, palmiii, add the game's title after a slash)",
                "Handhelds with games of their own: Nintendo DS (set nds) and Nintendo DSi (set dsi), with the game file's name after a slash, e.g. nds/007 - Blood Stone (USA)",
                "Consoles: ColecoVision (with RetroAchievements), Atari 2600 and 7800 (sets a2600 and a7800, with RetroAchievements), Atari 5200 (set a5200), Casio PV-1000 (set pv1000), Philips CD-i (set cdi), Fairchild Channel F (set channelf, with RetroAchievements), each with the game's title after a slash, e.g. a2600/Pitfall!, Amiga CD32 (set cd32), Commodore CDTV (set cdtv), VTech CreatiVision (set crvision), Nikko digiBLAST (set digiblast), Mattel Intellivision, Intellivision II and with the Entertainment Computer System (sets intv, intv2 and intvecs, with RetroAchievements), Epoch Super Cassette Vision (set scv, with RetroAchievements), Emerson Arcadia 2001 (set arcadia, with RetroAchievements), Radofin 1292 / 1392 APVS and the VC 4000 family (Interton VC 4000, Grundig, Acetronic MPU, Hanimex HMG, Prinztronic VC 6000, Voltmace Database and other clones), Entex Adventure Vision, APF M-1000 / MP1000, Bally Astrocade (Professional Arcade, Home Library Computer), Epoch Cassette Vision (set cassvisn, add the game name after a slash, e.g. cassvisn/Galaxian), Gakken Compact Vision TV Boy (set ctvboy, e.g. ctvboy/Frogger), Mattel HyperScan (set hyperscan, add the disc name after a slash, e.g. hyperscan/Spider-Man (USA)), Bandai Playdia (set playdia, add the disc name after a slash, e.g. playdia/Mari-nee no Heya (Japan)), ZAPiT Game Wave (set gamewave, add the disc name after a slash, e.g. gamewave/Zap 21 (USA)), ColecoVision carts (through the Adam), Sega Game Gear, Sega Master System, Sega Genesis / Mega Drive and NES / Famicom (sets gamegear, sms, genesis and nes, add the cartridge's name after a slash; with RetroAchievements), Casio Loopy, VTech V.Smile, V.Smile Motion and V.Smile Baby",
                "MSX computers: Sony HB-75P (MSX, set hb75p), HB-F700P (MSX2, set hbf700p) and HB-F1XV (MSX2+, set hbf1xv), with the game's title after a slash, e.g. hbf700p/Actman; with RetroAchievements",
                "Virtual pets and tabletops: Egg Pet (Generation 1, Angel, Ocean), Bandai Digital Monster (Ver. 1, 2 and 3), Digimon Color, Chibi Pachi: Alien Fever, Coleco Alien Attack, Tomy Alien Chase, Playskool Alphie, Coleco Amaze-A-Tron, Milton Bradley Arcade Mania, Bambino Basketball; LED and LCD games: Kmart Dunk 'n Sunk and Dr. Dunk, Entex Electronic Baseball 1, 2 and 3, Basketball 2 and Black Knight Pinball, Tiger Deluxe Football, Epoch Electronic Football and Dracula, Entex Space Invader, Super Space Invader 2, Galaxian 2 and Color Football 4, Epoch Invader From Space, Elektronika Basketbol, Marx Electronic Bowling, Ideal Electronic Detective, Conic Electronic I.Q., Takara e-kara (with its European and Pro Headset versions), Entex Pac Man 2, Epoch Excite Bowling, Croket! Banker Battle and five Doraemon TV games, Tandy Arrange Ball, Parker Brothers Bank Shot, Epoch Astro Command, Elektronika Ataka Asteroidov and Autoslalom, Mattel Auto Race",
                "Chess computers: Mephisto Academy, Almeria, Amsterdam and Berlin, ARB V2 Sargon 4.0, Novag Accord and Beluga, Fidelity Voice Chess Challenger and Advanced Voice Chess Challenger, Elektor AVR-Max and ATM18 Mini Chess Computer; Fidelity Backgammon Challenger",
                "Computers: PLATO terminal (with its CDC Cyber mainframe), Telnet terminal (online text games), Commodore 64, Commodore 128, CP/M computer (Zork, Ladder and other .COM games, no ROMs), Acorn Electron (set electron, add the game's title after a slash), Matra Alice 32 and 90 (sets alice32 and alice90), Apple I (set apple1), Apple IIGS (sets apple2gs and apple2gsr1, e.g. apple2gs/The Immortal), Atari ST (set atarist, e.g. atarist/Klax), Acorn Atom (set atom), Camputers Lynx 48K, 96K and 128K (sets lynx48k, lynx96k, lynx128k), Bandai RX-78 Gundam (set rx78), Luxor ABC 80 (set abc80), Commodore 16 and Plus/4 (sets c16 and plus4), Commodore PET 2001, PET 4032 and CBM 8032 (sets pet2001, pet4032, cbm8032), EACA Colour Genie (set cgenie), Compucolor II (set compclr2), RCA COSMAC VIP (set vip), DAI Personal Computer (set dai), FreeBSD 4.11 (from its own disc 2), Heathkit H8, H88, H89 and H11 (sets h8, h88, h89; the H11 only needs the terminal's heath_tlb), HP 48SX, 48GX and 49G (sets hp48sx, hp48gx, hp49g), Atari Lynx and Microvision (just the games), National JR-100 and JR-200 (sets jr100, jr200, jr200u), Memotech MTX512 (set mtx512), Meritum I (sets meritum1, meritum2), Microbee (sets mbee, mbeeic, mbeeppc), Microtan 65 (sets mt65, tanbus_tanex), Mitsubishi Multi 8 (set multi8), Nascom 1 and 2 (sets nascom1, nascom2, nascom_socket), NEC TK-80 and TK-80BS (sets tk80, tk80bs), Neo Geo (sets aes, neogeo), Neo Geo CD (sets neocdz, neocd), Neo Geo Pocket and Pocket Color (sets ngp, ngpc), Nintendo 64, Nuon and Magnavox Odyssey (need no files), Odyssey 2, Videopac G7000 and G7400 and Jopac (sets odyssey2, videopac, videopacp, jopac, i8244, ef9340_1), NewBrain AD and A (set newbrain), MessagePad 2000, 2100 and eMate 300 (sets mp2000, mp2100, emate), Superboard II, Challenger 1P and UK101 (sets sb2m600b, c1p, uk101), Atari Jaguar (set jaguar), HP-85 and HP-86B (sets hp85, hp86b, hp82937), IBM 5100 and 5110 (sets ibm5100, ibm5110), Interact Model One (set interact), KIM-1 (set kim1), Laser 200 and VZ-200 (sets laser200, laser210), Java phone games (add .jar files), Hugo interactive fiction (add .hex stories), Glulx interactive fiction (.ulx and .gblorb stories, set glulx), Exelvision EXL 100 (set exl100), Dragon 32 and 64 (sets dragon32 and dragon64), Exidy Sorcerer (set sorcerer), Fujitsu FM-7 and FM77AV (sets fm7 and fm77av), Galaksija (set galaxy), Jupiter Ace (set jupace), Mattel Aquarius (set aquarius), Enterprise 64 and 128 (sets ep64 and ep128), Amstrad CPC 464 and 6128 (sets cpc464 and cpc6128, with RetroAchievements), Amstrad PCW 8256 and 9512 (sets pcw8256 and pcw9512, e.g. pcw8256/Bounder), Atari 400 / 800 / XL / XE, Coleco Adam, Acorn Archimedes, A7000 and System 1, BBC Micro and Master, Apple //e (enhanced), AIM 65, Altair 8800, TM 990/189, AT&T UNIX PC, NGEN CP-001, BeOS 5 on a Pentium PC (set beos); Bandai children's laptops: Anpanman PC, Anpanman Color PC Smart, Disney Wonderful Dream PC, Disney Wonderful Sweet PC, Doraemon PC",
                "Gadgets: 4004 Nixie Clock",
            ),
        ),
        Info("pocketpear", listOf("PocketPear"), listOf("com.hcode91.pocketpear"), "iPhone (iOS) games (experimental)"),
        Info(
            "pocketr5900", listOf("PocketR5900", "PS2Recomp"), listOf("com.ps2x.runner", "com.hcode91.pocketr5900"),
            "Sony PlayStation 2 (static recompiler, experimental)",
            listOf("Recompiles a PS2 game's code ahead of time instead of emulating it as it runs."),
        ),
        Info("pockettrophy", listOf("PocketTrophy"), listOf("com.hcode91.pockettrophy"), "Sony PlayStation 3", listOf("ARMSX3 with custom trophies.")),
        Info(
            "pocketpager", listOf("PocketPager"), listOf("com.hcode91.pocketpager"), "RIM two-way pagers and the BlackBerry Bold 9000 and 9900",
            listOf("RIM 850, 857, 950 and 957 pagers (hardware emulation)", "BlackBerry Bold 9000 with OS 5.0 (RIM's Java OS on its own VM)", "BlackBerry Bold 9900 with OS 7.1 (touchscreen, OpenGL ES drawn in software)"),
        ),
        Info(
            "pocketkiln", listOf("PocketKiln"), listOf("com.hcode91.pocketkiln"), "PC and iPhone games recompiled to native Android",
            listOf("Sonic Adventure DX (Steam version)", "iPhone: Marble Blast Mobile, Glyder 2 (iPad), Battlefield: Bad Company 2"),
        ),
        Info("pocketcentury", listOf("PocketCentury"), listOf("com.hcode91.pocketcentury"), "100-in-1 Retro Gaming Console (SY-909)"),
        Info("pocketcarioca", listOf("PocketCarioca", "Zeebx"), listOf("com.hcode91.pocketcarioca", "io.github.zeebxteam.zeebx"), "Zeebo"),
        Info("pocketchroma", listOf("PocketChroma"), listOf("com.hcode91.pocketchroma"), "M&D Monon Color"),
        Info(
            "pocketpenguin", listOf("PocketPenguin"), listOf("com.hcode91.pocketpenguin"),
            "GP2X F100 / F200, GP2X Wiz, GP2X Caanoo",
            listOf("GP2X F100 and F200", "GP2X Wiz", "GP2X Caanoo"),
        ),
        Info("pocketsprout", listOf("PocketSprout"), listOf("com.hcode91.pocketsprout"), "LeapFrog Didj"),
        Info(
            "pocketreel", listOf("PocketReel"), listOf("com.hcode91.pocketreel"),
            "VideoNow discs (XP, Color / Jr / Color FX, black and white)",
            listOf("Includes the VideoNow XP interactive adventures and quiz discs."),
        ),
        Info(
            "swfpocket", listOf("SWF Pocket", "SWFlash"), listOf("dev.swfpocket"), "Flash (.swf) games and animations",
            listOf("Plays self-contained .swf files through Ruffle, offline.", "ActionScript 1/2/3 support varies by movie."),
        ),
        Info(
            "rpgpocket", listOf("RPG Pocket", "RPG Pocket Rebuilt"), listOf("com.rpgpocket.rebuilt", "com.rpgpocket"),
            "RPG Maker games (2000/2003, XP, VX, VX Ace, MV, MZ)",
            listOf(
                "RPG Maker 2000 / 2003: EasyRPG Player (WebAssembly)",
                "RPG Maker MV / MZ: in a WebView",
                "RPG Maker XP / VX / VX Ace: native mkxp-z, experimental (Android 11+)",
            ),
        ),
    )

    /** Lowercase letters and digits only, so "Bachata S4+" and "bachatas4" match. */
    fun norm(s: String): String = buildString { s.lowercase().forEach { if (it.isLetterOrDigit()) append(it) } }

    private val byName: Map<String, Info> = buildMap { all.forEach { i -> i.names.forEach { put(norm(it), i) } } }

    /** The emulator an app or saved entry is, from its package first, then its name. */
    fun find(name: String, pkg: String = ""): Info? {
        if (pkg.isNotBlank()) {
            all.firstOrNull { i -> i.pkgs.any { pkg == it || pkg.startsWith("$it.") } }
                ?.let { return it }
        }
        return byName[norm(name)]
    }

    fun byKey(key: String) = all.firstOrNull { it.key == key }

    /** The systems line for an emulator: what you typed, or else what's known about it. */
    fun summaryFor(e: EmuEntry): String = e.systems.ifBlank { find(e.name, e.pkg)?.summary.orEmpty() }
}
