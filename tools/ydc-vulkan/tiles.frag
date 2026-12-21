#version 450
layout(location=0) out vec4 color;
layout(push_constant) uniform Parameters { uint parity; } p;
void main() {
    color = vec4(1, float(p.parity), 1, 1);
}
