#veil:buffer veil:camera VeilCamera

// The lens's tables (LensTable): each module's worked out once a frame for its nearest sources that ask, each in its
// place in the atlas (lens_tables, LENS_TABLES_WIDTH by LENS_TABLES_HEIGHT), six float4s a place
// (create_astronautics:lens_tables, made from the modules: lensTablesAll). Where nothing's tabled, nothing.

#include create_astronautics:lens_tables

layout(location = 0) out vec4 Table0;
layout(location = 1) out vec4 Table1;
layout(location = 2) out vec4 Table2;
layout(location = 3) out vec4 Table3;
layout(location = 4) out vec4 Table4;
layout(location = 5) out vec4 Table5;

void main() {
    Table0 = vec4(0.0);
    Table1 = vec4(0.0);
    Table2 = vec4(0.0);
    Table3 = vec4(0.0);
    Table4 = vec4(0.0);
    Table5 = vec4(0.0);
    lensTablesAll(ivec2(gl_FragCoord.xy), Table0, Table1, Table2, Table3, Table4, Table5);
}
