package com.example.almanac

/**
 * One dot (star) in the sky, saved with its fixed map address so we can connect the dots.
 */
data class ConstellationStar(
    val raHours: Double,
    val decDeg: Double
)

/**
 * One star pattern (like Orion or the Big Dipper): its stars and the lines linking them.
 */
data class ConstellationDef(
    val id: String,
    val name: String,
    val stars: List<ConstellationStar>,
    val edges: List<Pair<Int, Int>>,
    val labelIndex: Int = 0
)

/**
 * Built-in offline list of 37 star patterns covering Polaris and all 57 navigation stars.
 */
object ConstellationCatalog {

    private fun s(raHours: Double, decDeg: Double) = ConstellationStar(raHours, decDeg)

    val constellations: List<ConstellationDef> = listOf(
        ConstellationDef(
            id = "UMA",
            name = "Ursa Major",
            stars = listOf(
                s(11.062, 61.751), // 0 Dubhe
                s(11.031, 56.382), // 1 Merak
                s(11.897, 53.695), // 2 Phecda
                s(12.257, 57.033), // 3 Megrez
                s(12.900, 55.960), // 4 Alioth
                s(13.399, 54.925), // 5 Mizar
                s(13.792, 49.313)  // 6 Alkaid
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 0, 3 to 4, 4 to 5, 5 to 6),
            labelIndex = 3
        ),
        ConstellationDef(
            id = "UMI",
            name = "Ursa Minor",
            stars = listOf(
                s(2.530, 89.264),  // 0 Polaris
                s(17.537, 86.586), // 1 Yildun
                s(16.766, 82.037), // 2 Epsilon UMi
                s(15.734, 77.794), // 3 Zeta UMi
                s(14.845, 74.156), // 4 Kochab
                s(15.345, 71.834), // 5 Pherkad
                s(16.292, 75.755)  // 6 Eta UMi
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4, 4 to 5, 5 to 6, 6 to 3),
            labelIndex = 3
        ),
        ConstellationDef(
            id = "CAS",
            name = "Cassiopeia",
            stars = listOf(
                s(0.153, 59.150),  // 0 Caph
                s(0.675, 56.537),  // 1 Schedar
                s(0.945, 60.717),  // 2 Gamma Cas
                s(1.430, 60.235),  // 3 Ruchbah
                s(1.907, 63.670)   // 4 Segin
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4),
            labelIndex = 2
        ),
        ConstellationDef(
            id = "ORI",
            name = "Orion",
            stars = listOf(
                s(5.919, 7.407),   // 0 Betelgeuse
                s(5.419, 6.350),   // 1 Bellatrix
                s(5.533, -0.299),  // 2 Mintaka
                s(5.604, -1.202),  // 3 Alnilam
                s(5.679, -1.943),  // 4 Alnitak
                s(5.796, -9.670),  // 5 Saiph
                s(5.242, -8.202),  // 6 Rigel
                s(5.586, 9.934)    // 7 Meissa
            ),
            edges = listOf(
                0 to 7, 7 to 1, 0 to 1,
                1 to 2, 0 to 4,
                2 to 3, 3 to 4,
                2 to 6, 4 to 5, 5 to 6
            ),
            labelIndex = 3
        ),
        ConstellationDef(
            id = "CMA",
            name = "Canis Major",
            stars = listOf(
                s(6.752, -16.716), // 0 Sirius
                s(6.378, -17.956), // 1 Mirzam
                s(7.063, -15.633), // 2 Muliphein
                s(7.140, -26.393), // 3 Wezen
                s(6.977, -28.972), // 4 Adhara
                s(7.402, -29.303), // 5 Aludra
                s(6.338, -30.063)  // 6 Furud
            ),
            edges = listOf(1 to 0, 0 to 2, 0 to 3, 3 to 4, 4 to 6, 3 to 5),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "CMI",
            name = "Canis Minor",
            stars = listOf(
                s(7.655, 5.225),   // 0 Procyon
                s(7.453, 8.289)    // 1 Gomeisa
            ),
            edges = listOf(0 to 1),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "TAU",
            name = "Taurus",
            stars = listOf(
                s(4.599, 16.509),  // 0 Aldebaran
                s(4.477, 19.180),  // 1 Ain
                s(4.330, 15.628),  // 2 Gamma Tau
                s(4.382, 17.542),  // 3 Delta Tau
                s(5.438, 28.607),  // 4 Elnath
                s(5.627, 21.143)   // 5 Zeta Tau
            ),
            edges = listOf(0 to 2, 2 to 3, 3 to 1, 0 to 5, 1 to 4),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "GEM",
            name = "Gemini",
            stars = listOf(
                s(7.755, 28.026),  // 0 Pollux
                s(7.577, 31.888),  // 1 Castor
                s(6.629, 16.399),  // 2 Alhena
                s(7.335, 21.982),  // 3 Wasat
                s(6.732, 25.131),  // 4 Mebsuta
                s(6.383, 22.514),  // 5 Tejat
                s(7.069, 20.570)   // 6 Mekbuda
            ),
            edges = listOf(0 to 1, 0 to 3, 3 to 6, 6 to 2, 1 to 4, 4 to 5),
            labelIndex = 3
        ),
        ConstellationDef(
            id = "AUR",
            name = "Auriga",
            stars = listOf(
                s(5.278, 45.998),  // 0 Capella
                s(5.992, 44.947),  // 1 Menkalinan
                s(5.995, 37.213),  // 2 Theta Aur
                s(5.438, 28.607),  // 3 Elnath
                s(4.950, 33.166)   // 4 Hassaleh
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4, 4 to 0),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "LEO",
            name = "Leo",
            stars = listOf(
                s(10.140, 11.967), // 0 Regulus
                s(10.122, 16.763), // 1 Eta Leo
                s(10.333, 19.842), // 2 Algieba
                s(10.278, 23.417), // 3 Adhafera
                s(9.764, 26.007),  // 4 Rasalas
                s(11.235, 20.524), // 5 Zosma
                s(11.237, 15.430), // 6 Chertan
                s(11.818, 14.572)  // 7 Denebola
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4, 2 to 5, 5 to 7, 7 to 6, 6 to 0, 5 to 6),
            labelIndex = 2
        ),
        ConstellationDef(
            id = "BOO",
            name = "Boötes",
            stars = listOf(
                s(14.261, 19.182), // 0 Arcturus
                s(13.911, 18.398), // 1 Muphrid
                s(14.750, 27.074), // 2 Izar
                s(15.032, 40.391), // 3 Nekkar
                s(14.535, 38.308), // 4 Seginus
                s(14.531, 30.371)  // 5 Rho Boo
            ),
            edges = listOf(1 to 0, 0 to 2, 2 to 3, 3 to 4, 4 to 5, 5 to 0),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "VIR",
            name = "Virgo",
            stars = listOf(
                s(13.420, -11.161), // 0 Spica
                s(13.578, -0.596),  // 1 Heze
                s(12.694, -1.449),  // 2 Porrima
                s(12.927, 3.397),   // 3 Auva
                s(13.036, 10.959),  // 4 Vindemiatrix
                s(11.845, 1.765)    // 5 Zavijava
            ),
            edges = listOf(0 to 1, 1 to 3, 3 to 4, 3 to 2, 2 to 5, 2 to 0),
            labelIndex = 2
        ),
        ConstellationDef(
            id = "CYG",
            name = "Cygnus",
            stars = listOf(
                s(20.690, 45.280), // 0 Deneb
                s(20.370, 40.257), // 1 Sadr
                s(19.512, 27.960), // 2 Albireo
                s(20.770, 33.970), // 3 Gienah Cyg
                s(19.750, 45.131)  // 4 Fawaris
            ),
            edges = listOf(0 to 1, 1 to 2, 3 to 1, 1 to 4),
            labelIndex = 1
        ),
        ConstellationDef(
            id = "LYR",
            name = "Lyra",
            stars = listOf(
                s(18.616, 38.784), // 0 Vega
                s(18.746, 37.605), // 1 Zeta Lyr
                s(18.908, 36.899), // 2 Delta2 Lyr
                s(18.982, 32.690), // 3 Sulafat
                s(18.835, 33.363)  // 4 Sheliak
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4, 4 to 1),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "AQL",
            name = "Aquila",
            stars = listOf(
                s(19.846, 8.868),  // 0 Altair
                s(19.771, 10.613), // 1 Tarazed
                s(19.922, 6.407),  // 2 Alshain
                s(19.090, 13.863), // 3 Zeta Aql
                s(19.425, 3.115),  // 4 Delta Aql
                s(20.188, -0.821)  // 5 Theta Aql
            ),
            edges = listOf(1 to 0, 0 to 2, 0 to 4, 4 to 3, 4 to 5),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "PEG",
            name = "Pegasus",
            stars = listOf(
                s(23.079, 15.205), // 0 Markab
                s(23.063, 28.083), // 1 Scheat
                s(0.140, 29.090),  // 2 Alpheratz
                s(0.221, 15.184),  // 3 Algenib
                s(22.691, 10.831), // 4 Homam
                s(22.170, 6.198),  // 5 Biham
                s(21.736, 9.875)   // 6 Enif
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 0, 0 to 4, 4 to 5, 5 to 6),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "AND",
            name = "Andromeda",
            stars = listOf(
                s(0.140, 29.090),  // 0 Alpheratz
                s(0.655, 30.861),  // 1 Delta And
                s(1.162, 35.621),  // 2 Mirach
                s(2.065, 42.330)   // 3 Almach
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3),
            labelIndex = 2
        ),
        ConstellationDef(
            id = "PER",
            name = "Perseus",
            stars = listOf(
                s(3.405, 49.861),  // 0 Mirfak
                s(3.136, 40.956),  // 1 Algol
                s(3.715, 47.788),  // 2 Delta Per
                s(3.964, 40.010),  // 3 Epsilon Per
                s(3.902, 31.884),  // 4 Zeta Per
                s(3.080, 53.506)   // 5 Gamma Per
            ),
            edges = listOf(5 to 0, 0 to 1, 0 to 2, 2 to 3, 3 to 4),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "ARI",
            name = "Aries",
            stars = listOf(
                s(2.120, 23.462),  // 0 Hamal
                s(1.911, 20.808),  // 1 Sheratan
                s(1.892, 19.295),  // 2 Mesarthim
                s(3.194, 19.727)   // 3 Botein
            ),
            edges = listOf(2 to 1, 1 to 0, 0 to 3),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "CET",
            name = "Cetus",
            stars = listOf(
                s(3.038, 4.090),   // 0 Menkar
                s(2.722, 3.236),   // 1 Kaffaljidhma
                s(2.322, -2.978),  // 2 Mira
                s(1.858, -10.335), // 3 Baten Kaitos
                s(0.726, -17.987)  // 4 Diphda
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4),
            labelIndex = 2
        ),
        ConstellationDef(
            id = "DRA",
            name = "Draco",
            stars = listOf(
                s(17.943, 51.489), // 0 Eltanin
                s(17.507, 52.301), // 1 Rastaban
                s(17.537, 55.173), // 2 Nu Dra
                s(17.892, 56.873), // 3 Xi Dra
                s(17.147, 65.715), // 4 Zeta Dra
                s(16.400, 61.514), // 5 Eta Dra
                s(15.415, 58.966), // 6 Iota Dra
                s(14.073, 64.376), // 7 Thuban
                s(11.523, 69.331)  // 8 Giausar
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 0, 3 to 4, 4 to 5, 5 to 6, 6 to 7, 7 to 8),
            labelIndex = 4
        ),
        ConstellationDef(
            id = "CRB",
            name = "Corona Borealis",
            stars = listOf(
                s(15.578, 26.715), // 0 Alphecca
                s(15.464, 29.106), // 1 Nusakan
                s(15.549, 31.359), // 2 Theta CrB
                s(15.712, 26.296), // 3 Gamma CrB
                s(15.826, 26.068), // 4 Delta CrB
                s(15.959, 26.878)  // 5 Epsilon CrB
            ),
            edges = listOf(2 to 1, 1 to 0, 0 to 3, 3 to 4, 4 to 5),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "SCO",
            name = "Scorpius",
            stars = listOf(
                s(16.091, -19.805), // 0 Graffias
                s(16.006, -22.622), // 1 Dschubba
                s(15.981, -26.114), // 2 Pi Sco
                s(16.490, -26.432), // 3 Antares
                s(16.836, -34.293), // 4 Larawag
                s(16.901, -42.362), // 5 Zeta Sco
                s(17.622, -42.998), // 6 Sargas
                s(17.560, -37.104)  // 7 Shaula
            ),
            edges = listOf(0 to 1, 1 to 2, 1 to 3, 3 to 4, 4 to 5, 5 to 6, 6 to 7),
            labelIndex = 3
        ),
        ConstellationDef(
            id = "SGR",
            name = "Sagittarius",
            stars = listOf(
                s(18.097, -30.424), // 0 Alnasl
                s(18.350, -29.828), // 1 Kaus Media
                s(18.466, -25.422), // 2 Kaus Borealis
                s(18.403, -34.385), // 3 Kaus Australis
                s(18.761, -26.991), // 4 Phi Sgr
                s(18.921, -26.297), // 5 Nunki
                s(19.044, -29.880)  // 6 Ascella
            ),
            edges = listOf(0 to 1, 1 to 2, 1 to 3, 2 to 4, 4 to 5, 5 to 6, 6 to 3, 3 to 0, 4 to 6),
            labelIndex = 1
        ),
        ConstellationDef(
            id = "OPH",
            name = "Ophiuchus",
            stars = listOf(
                s(17.582, 12.560),  // 0 Rasalhague
                s(17.725, 4.567),   // 1 Cebalrai
                s(17.173, -15.725), // 2 Sabik
                s(16.619, -10.567), // 3 Zeta Oph
                s(16.239, -3.694),  // 4 Yed Prior
                s(16.961, 9.375)    // 5 Kappa Oph
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4, 4 to 5, 5 to 0),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "CEN",
            name = "Centaurus",
            stars = listOf(
                s(14.660, -60.834), // 0 Rigil Kentaurus
                s(14.064, -60.373), // 1 Hadar
                s(13.665, -53.466), // 2 Epsilon Cen
                s(13.926, -47.288), // 3 Zeta Cen
                s(14.111, -36.370), // 4 Menkent
                s(12.692, -48.960)  // 5 Muhlifain
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4, 2 to 5),
            labelIndex = 2
        ),
        ConstellationDef(
            id = "CRU",
            name = "Crux",
            stars = listOf(
                s(12.443, -63.099), // 0 Acrux
                s(12.519, -57.113), // 1 Gacrux
                s(12.795, -59.689), // 2 Mimosa
                s(12.252, -58.749)  // 3 Imai
            ),
            edges = listOf(0 to 1, 2 to 3),
            labelIndex = 1
        ),
        ConstellationDef(
            id = "CAR",
            name = "Carina",
            stars = listOf(
                s(6.399, -52.696),  // 0 Canopus
                s(8.375, -59.510),  // 1 Avior
                s(9.285, -59.275),  // 2 Aspidiske
                s(9.220, -69.717)   // 3 Miaplacidus
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3),
            labelIndex = 1
        ),
        ConstellationDef(
            id = "VEL",
            name = "Vela",
            stars = listOf(
                s(9.133, -43.433),  // 0 Suhail
                s(8.159, -47.337),  // 1 Regor
                s(8.745, -54.709),  // 2 Alsephina
                s(9.369, -55.011)   // 3 Markeb
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 0),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "TRA",
            name = "Triangulum Australe",
            stars = listOf(
                s(16.811, -69.028), // 0 Atria
                s(15.919, -63.431), // 1 Beta TrA
                s(15.315, -68.679)  // 2 Gamma TrA
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 0),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "PSA",
            name = "Piscis Austrinus",
            stars = listOf(
                s(22.961, -29.622), // 0 Fomalhaut
                s(22.678, -27.044), // 1 Epsilon PsA
                s(22.525, -32.346), // 2 Beta PsA
                s(22.932, -32.539)  // 3 Delta PsA
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 0),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "GRU",
            name = "Grus",
            stars = listOf(
                s(22.137, -46.961), // 0 Al Na'ir
                s(22.711, -46.885), // 1 Tiaki
                s(21.899, -37.365)  // 2 Gamma Gru
            ),
            edges = listOf(2 to 0, 0 to 1),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "PAV",
            name = "Pavo",
            stars = listOf(
                s(20.427, -56.735), // 0 Peacock
                s(20.749, -66.203), // 1 Beta Pav
                s(20.145, -66.182), // 2 Delta Pav
                s(21.441, -65.366)  // 3 Gamma Pav
            ),
            edges = listOf(0 to 1, 1 to 2, 1 to 3),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "ERI",
            name = "Eridanus",
            stars = listOf(
                s(5.131, -5.086),   // 0 Cursa
                s(3.967, -13.509),  // 1 Zaurak
                s(3.721, -9.763),   // 2 Rana
                s(2.971, -40.305),  // 3 Acamar
                s(2.275, -51.512),  // 4 Phi Eri
                s(1.629, -57.237)   // 5 Achernar
            ),
            edges = listOf(0 to 2, 2 to 1, 1 to 3, 3 to 4, 4 to 5),
            labelIndex = 3
        ),
        ConstellationDef(
            id = "PHE",
            name = "Phoenix",
            stars = listOf(
                s(0.438, -42.306),  // 0 Ankaa
                s(1.101, -46.718),  // 1 Beta Phe
                s(1.473, -43.318)   // 2 Gamma Phe
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 0),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "HYA",
            name = "Hydra",
            stars = listOf(
                s(8.780, 6.419),    // 0 Epsilon Hya
                s(8.923, 5.946),    // 1 Zeta Hya
                s(9.460, -8.659),   // 2 Alphard
                s(10.827, -16.194), // 3 Nu Hya
                s(13.315, -23.172)  // 4 Gamma Hya
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4),
            labelIndex = 2
        ),
        ConstellationDef(
            id = "CRV",
            name = "Corvus",
            stars = listOf(
                s(12.263, -17.542), // 0 Gienah
                s(12.498, -16.515), // 1 Algorab
                s(12.573, -23.397), // 2 Kraz
                s(12.169, -22.620)  // 3 Minkar
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 0),
            labelIndex = 0
        ),
        ConstellationDef(
            id = "LIB",
            name = "Libra",
            stars = listOf(
                s(14.848, -16.042), // 0 Zubenelgenubi
                s(15.283, -9.383),  // 1 Zubeneschamali
                s(15.068, -25.282)  // 2 Sigma Lib
            ),
            edges = listOf(0 to 1, 1 to 2, 2 to 0),
            labelIndex = 0
        )
    )

    private val constellationByBodyId: Map<String, String> = mapOf(
        "POLARIS" to "Ursa Minor",
        "ALPHERATZ" to "Andromeda",
        "ANKAA" to "Phoenix",
        "SCHEDAR" to "Cassiopeia",
        "DIPHDA" to "Cetus",
        "ACHERNAR" to "Eridanus",
        "HAMAL" to "Aries",
        "ACAMAR" to "Eridanus",
        "MENKAR" to "Cetus",
        "MIRFAK" to "Perseus",
        "ALDEBARAN" to "Taurus",
        "RIGEL" to "Orion",
        "CAPELLA" to "Auriga",
        "BELLATRIX" to "Orion",
        "ELNATH" to "Taurus",
        "ALNILAM" to "Orion",
        "BETELGEUSE" to "Orion",
        "CANOPUS" to "Carina",
        "SIRIUS" to "Canis Major",
        "ADHARA" to "Canis Major",
        "PROCYON" to "Canis Minor",
        "POLLUX" to "Gemini",
        "AVIOR" to "Carina",
        "SUHAIL" to "Vela",
        "MIAPLACIDUS" to "Carina",
        "ALPHARD" to "Hydra",
        "REGULUS" to "Leo",
        "DUBHE" to "Ursa Major",
        "DENEBOLA" to "Leo",
        "GIENAH" to "Corvus",
        "ACRUX" to "Crux",
        "GACRUX" to "Crux",
        "ALIOTH" to "Ursa Major",
        "SPICA" to "Virgo",
        "ALKAID" to "Ursa Major",
        "HADAR" to "Centaurus",
        "MENKENT" to "Centaurus",
        "ARCTURUS" to "Boötes",
        "RIGIL_KENTAURUS" to "Centaurus",
        "ZUBENELGENUBI" to "Libra",
        "KOCHAB" to "Ursa Minor",
        "ALPHECCA" to "Corona Borealis",
        "ANTARES" to "Scorpius",
        "ATRIA" to "Triangulum Australe",
        "SABIK" to "Ophiuchus",
        "SHAULA" to "Scorpius",
        "RASALHAGUE" to "Ophiuchus",
        "ELTANIN" to "Draco",
        "KAUS_AUSTRALIS" to "Sagittarius",
        "VEGA" to "Lyra",
        "NUNKI" to "Sagittarius",
        "ALTAIR" to "Aquila",
        "PEACOCK" to "Pavo",
        "DENEB" to "Cygnus",
        "ENIF" to "Pegasus",
        "AL_NAIR" to "Grus",
        "FOMALHAUT" to "Piscis Austrinus",
        "MARKAB" to "Pegasus"
    )

    fun constellationForBody(body: CelestialBody): String? =
        if (body.category == BodyCategory.SOLAR_SYSTEM) {
            "Solar System"
        } else {
            constellationByBodyId[body.id.uppercase()]
        }
}
