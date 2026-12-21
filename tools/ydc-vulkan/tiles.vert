#version 450
void main() {
    // Two triangles per grid cell, then repeat the grid for additional overdraw.
    const vec2 offsets[6] = vec2[](vec2(0,0), vec2(1,0), vec2(0,1), vec2(0,1), vec2(1,0), vec2(1,1));
    int cell = gl_InstanceIndex % 65536;
    vec2 pos = vec2(cell % 256, cell / 256) + offsets[gl_VertexIndex];
    gl_Position = vec4(pos / 128.0 - 1.0, 0.0, 1.0);
}
