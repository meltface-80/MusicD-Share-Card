package com.musicd.sharecard.genre

/** Key, title and styles, in the order they are listed on the screen. */
internal val GENRE_STYLES: List<Triple<String, String, String>> = listOf(
    Triple(
        "rock", "Rock",
        "AOR, Art Rock, Blues Rock, Classic Rock, Glam Rock, Hard Rock, Heavy Psych, Jam Band, Krautrock, " +
            "Neo-Psychedelia, Pop Rock, Progressive Rock, Psychedelic Rock, Rock and Roll, Rockabilly, " +
            "Soft Rock, Southern Rock, Space Rock, Stoner Rock, Surf Rock"
    ),
    Triple(
        "metal", "Metal",
        "Black Metal, Death Metal, Djent, Doom Metal, Drone Metal, Folk Metal, Gothic Metal, Grindcore, " +
            "Groove Metal, Heavy Metal, Industrial Metal, Metalcore, Nu Metal, Post-Metal, Power Metal, " +
            "Progressive Metal, Sludge Metal, Speed Metal, Symphonic Metal, Thrash Metal"
    ),
    Triple(
        "alt", "Alt. & Indie",
        "Alternative Rock, Art Punk, Britpop, Darkwave, Dream Pop, Emo, Experimental, Garage Rock, " +
            "Gothic Rock, Grunge, Hardcore Punk, Indie Pop, Indie Rock, Industrial, Jangle Pop, Lo-Fi, " +
            "Math Rock, New Wave, Noise, Noise Pop, Noise Rock, Post-Hardcore, Post-Punk, Post-Rock, Punk, Shoegaze, " +
            "Slowcore"
    ),
    Triple(
        "pop", "Pop",
        "Adult Contemporary, Art Pop, Baroque Pop, Bedroom Pop, Chamber Pop, City Pop, Dance-Pop, " +
            "Easy Listening, Electropop, Europop, Hyperpop, J-Pop, K-Pop, Power Pop, " +
            "Psychedelic Pop, Sophisti-Pop, Synth-Pop, Teen Pop, Traditional Pop"
    ),
    Triple(
        "electronic", "Electronic",
        "Acid House, Ambient, Breakbeat, Chillwave, Dark Ambient, Deep House, Disco, Downtempo, Drone, " +
            "Drum and Bass, Dub Techno, Dubstep, EBM, Electro, Electroacoustic, Electronica, Footwork, Glitch, " +
            "House, IDM, Indietronica, Jungle, Minimal Techno, New Age, Progressive House, Synthwave, Tech House, " +
            "Techno, Trance, Trip Hop, UK Garage, Vaporwave"
    ),
    Triple(
        "hiphop", "Hip-Hop",
        "Abstract Hip Hop, Alternative Hip Hop, Boom Bap, Cloud Rap, Conscious Hip Hop, Drill, " +
            "East Coast Hip Hop, Experimental Hip Hop, Gangsta Rap, Grime, Instrumental Hip Hop, Jazz Rap, " +
            "Lo-Fi Hip Hop, Pop Rap, Southern Hip Hop, Trap, Turntablism, UK Hip Hop, West Coast Hip Hop"
    ),
    Triple(
        "soul", "R&B & Soul",
        "Alternative R&B, Boogie, Contemporary R&B, Doo-Wop, Funk, Gospel, Motown, Neo Soul, " +
            "Northern Soul, Psychedelic Soul, Quiet Storm, R&B, Rhythm & Blues, Smooth Soul, Soul, " +
            "Southern Soul"
    ),
    Triple(
        "jazz", "Jazz",
        "Acid Jazz, Avant-Garde Jazz, Bebop, Big Band, Chamber Jazz, Contemporary Jazz, Cool Jazz, " +
            "Dixieland, Free Jazz, Gypsy Jazz, Hard Bop, Jazz-Funk, Jazz Fusion, Latin Jazz, Modal Jazz, " +
            "Nu Jazz, Post-Bop, Ragtime, Smooth Jazz, Soul Jazz, Spiritual Jazz, Swing, Vocal Jazz"
    ),
    Triple(
        "blues", "Blues",
        "Acoustic Blues, Boogie-Woogie, British Blues, Chicago Blues, Country Blues, Delta Blues, " +
            "Electric Blues, Jump Blues, Modern Blues, Punk Blues, Soul Blues, Texas Blues"
    ),
    Triple(
        "folk", "Folk",
        "American Primitive Guitar, Avant-Folk, Celtic, Contemporary Folk, Dark Folk, Folk Pop, Folk Rock, " +
            "Freak Folk, Indie Folk, Neofolk, Nordic Folk, Progressive Folk, Psychedelic Folk, " +
            "Singer-Songwriter, Traditional Folk"
    ),
    Triple(
        "country", "Country",
        "Alternative Country, Americana, Bluegrass, Contemporary Country, Country Pop, Country Rock, " +
            "Gothic Country, Honky Tonk, Outlaw Country, Progressive Bluegrass, Traditional Country, " +
            "Western Swing"
    ),
    Triple(
        "classical", "Classical",
        "Baroque, Chamber Music, Choral, Concerto, Contemporary Classical, Early Music, Impressionism, " +
            "Medieval, Minimalism, Modern Classical, Opera, Orchestral, Post-Minimalism, Renaissance, " +
            "Romantic Classical, Symphony"
    ),
    Triple(
        "reggae", "Reggae",
        "Dancehall, Dub, Dub Poetry, Lovers Rock, Ragga, Rocksteady, Roots Reggae, Ska, Ska Punk"
    ),
    Triple(
        "world", "World",
        "Afrobeat, Afrobeats, Amapiano, Bachata, Bhangra, Bollywood, Bossa Nova, Cumbia, Fado, Flamenco, " +
            "Highlife, Klezmer, Latin, Latin Pop, Merengue, MPB, Raï, Reggaeton, Salsa, Samba, Soukous, " +
            "Tango, Tishoumaren, Tropicália, Zouk"
    ),
    Triple(
        "film", "Soundtracks",
        "Film Score, Musical, Television Music, Video Game Music"
    )
)

private fun words(alternatives: String) = Regex("\\b(?:$alternatives)\\b")

/**
 * The words that lead a tag to a genre, for a tag the table does not name. The first that
 * matches wins, so the narrow stand before the broad: "stoner metal" is Metal and "indie jazz"
 * is Jazz. Tags are folded before they get here.
 */
internal val GENRE_WORDS: List<Pair<String, Regex>> = listOf(
    "film" to words(
        "soundtracks?|film|movie|scores?|musicals?|show tunes|stage and screen|video game|cinema|cinematic"
    ),
    "metal" to words("metal|metalcore|deathcore|thrash|doom|sludge|grindcore|goregrind|djent|nwobhm|blackgaze"),
    "classical" to words(
        "classical|baroque|operas?|operetta|orchestral|symphon\\w*|chamber music|chamber|concertos?|choral|choirs?|" +
            "lieder|oratorios?|renaissance|medieval|early music|minimalism|sacred music|art song"
    ),
    "electronic" to words("trip ?hop"),
    "hiphop" to words("hip ?hop|rap|trap|grime|drill|boom bap|turntablism"),
    "reggae" to words("reggae|dub|ska|rocksteady|dancehall|lovers rock"),
    "country" to words("country|bluegrass|americana|honky ?tonk|western swing|outlaw|alt ?country"),
    "jazz" to words("jazz|bebop|bop|swing|big band|ragtime|dixieland"),
    "soul" to words(
        "r and b|r ?n ?b|rhythm and blues|soul|neo ?soul|funk|motown|gospel|doo ?wop|quiet storm"
    ),
    "pop" to words("synth ?pop|electro ?pop|dance ?pop|euro ?pop|k ?pop|j ?pop"),
    "electronic" to words(
        "electronic|electronica|electro|techno|house|trance|ambient|idm|drum (?:n|and) bass|dnb|jungle|dubstep|edm|" +
            "dance|disco|downtempo|chill ?out|breakbeat|synthwave|new age|uk garage|footwork|electroclash"
    ),
    "alt" to words(
        "alternative|indie|shoegaze|post ?punk|punk|grunge|emo|screamo|new wave|britpop|lo ?fi|dream pop|noise|" +
            "post ?rock|math rock|garage|hardcore|goth|gothic|industrial|experimental|avant ?garde|darkwave|" +
            "coldwave|no wave|slowcore|sadcore"
    ),
    "folk" to words("folk|acoustic|singer songwriters?|celtic|traditional|cantautor\\w*"),
    "rock" to words("blues ?rock|southern rock"),
    "blues" to words("blues"),
    "rock" to words(
        "rock|prog|progressive|psychedelic|psychedelia|glam|rockabilly|surf|krautrock|stoner|aor|jam band"
    ),
    "pop" to words(
        "pop|adult contemporary|easy listening|schlager|lounge|crooners?|vocals?|cabaret|chanson|variete|" +
            "boy band|girl group"
    ),
    "world" to words(
        "world|latin|afro\\w*|african|brazil\\w*|bossa nova|mpb|samba|salsa|tango|flamenco|fado|cumbia|reggaeton|" +
            "bhangra|bollywood|middle eastern|arabic|asian|tropical|highlife|zouk|calypso|cuban|klezmer|balkan|" +
            "ethnic|soukous|merengue|bachata"
    )
)
