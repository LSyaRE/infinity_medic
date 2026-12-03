package com.luminesway.infinityclinic.cie10

// Catalog data: one "code;title" per line, sorted by code. Source and limits in LEEME.md.
// Kept as Kotlin text so every target (JVM, Android, iOS, JS, Wasm) reads it without a resource loader.
// ponytail: a few dozen codes; the full catalog (~12 000 lines) must be split into several constants
// (JVM caps a string constant at 64 KB) or moved to a resource file once a licensed source exists.
internal const val CIE10_CSV = """
A09;Diarrea y gastroenteritis de presunto origen infeccioso
A90;Fiebre del dengue [dengue clásico]
B34.9;Infección viral, no especificada
B82.9;Parasitosis intestinal, sin otra especificación
D50.9;Anemia por deficiencia de hierro sin otra especificación
E66.9;Obesidad, no especificada
E78.5;Hiperlipidemia no especificada
F32.9;Episodio depresivo, no especificado
F41.9;Trastorno de ansiedad, no especificado
G43.9;Migraña, no especificada
H10.9;Conjuntivitis, no especificada
H66.9;Otitis media, no especificada
I10;Hipertensión esencial (primaria)
J00;Rinofaringitis aguda [resfriado común]
J02.9;Faringitis aguda, no especificada
J03.9;Amigdalitis aguda, no especificada
J06.9;Infección aguda de las vías respiratorias superiores, no especificada
J11.1;Influenza con otras manifestaciones respiratorias, virus no identificado
J18.9;Neumonía, no especificada
J20.9;Bronquitis aguda, no especificada
J45.9;Asma, no especificada
K21.9;Enfermedad del reflujo gastroesofágico sin esofagitis
K29.7;Gastritis, no especificada
K30;Dispepsia
K52.9;Colitis y gastroenteritis no infecciosas, no especificadas
K59.0;Constipación
L20.9;Dermatitis atópica, no especificada
L30.9;Dermatitis, no especificada
M54.5;Lumbago no especificado
M79.1;Mialgia
N30.0;Cistitis aguda
N39.0;Infección de vías urinarias, sitio no especificado
R05;Tos
R10.4;Otros dolores abdominales y los no especificados
R11;Náusea y vómito
R50.9;Fiebre, no especificada
R51;Cefalea
Z00.0;Examen médico general
"""
