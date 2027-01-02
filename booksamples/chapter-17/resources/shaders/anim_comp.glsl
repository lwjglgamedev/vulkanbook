#version 450

const uint FLOATS_PER_VERTEX = 14;
const uint FLOATS_PER_WEIGHT = 8;

const uint OFFSET_POSITION  = 0;
const uint OFFSET_NORMAL    = 3;
const uint OFFSET_TANGENT   = 6;
const uint OFFSET_BITANGENT = 9;
const uint OFFSET_UV        = 12;

layout (local_size_x = 32, local_size_y = 1, local_size_z = 1) in;

layout (std430, set = 0, binding = 0) readonly buffer SrcBuf {
    float data[];
} src;

layout (std430, set = 1, binding = 0) readonly buffer WeightsBuf {
    float data[];
} influences;

layout (std430, set = 2, binding = 0) writeonly buffer DstBuf {
    float data[];
} dst;

layout (std430, set = 3, binding = 0) readonly buffer JointBuf {
    mat4 data[];
} joints;

vec3 readVec3(uint index) {
    return vec3(src.data[index], src.data[index + 1], src.data[index + 2]);
}

void writeVec3(uint index, vec3 value) {
    dst.data[index]     = value.x;
    dst.data[index + 1] = value.y;
    dst.data[index + 2] = value.z;
}

vec3 safeNormalize(vec3 v) {
    float lengthSquared = dot(v, v);
    return lengthSquared > 0.0 ? v * inversesqrt(lengthSquared) : vec3(0.0);
}

mat4 skinMatrix(uint vertex) {
    uint base = vertex * FLOATS_PER_WEIGHT;
    mat4 skin = mat4(0.0);
    float total = 0.0;

    for (uint i = 0; i < 4; i++) {
        float weight = influences.data[base + i];
        uint joint = uint(influences.data[base + 4 + i]);
        skin += weight * joints.data[joint];
        total += weight;
    }

    return total > 0.0 ? skin / total : mat4(1.0);
}

void main() {
    uint vertex = gl_GlobalInvocationID.x;

    if (vertex >= uint(src.data.length()) / FLOATS_PER_VERTEX) {
        return;
    }

    uint base = vertex * FLOATS_PER_VERTEX;

    mat4 skin = skinMatrix(vertex);
    mat3 linear = mat3(skin);
    mat3 normalMatrix = transpose(inverse(linear));

    vec4 position = skin * vec4(readVec3(base + OFFSET_POSITION), 1.0);

    writeVec3(base + OFFSET_POSITION,  position.xyz);
    writeVec3(base + OFFSET_NORMAL,    safeNormalize(normalMatrix * readVec3(base + OFFSET_NORMAL)));
    writeVec3(base + OFFSET_TANGENT,   safeNormalize(linear * readVec3(base + OFFSET_TANGENT)));
    writeVec3(base + OFFSET_BITANGENT, safeNormalize(linear * readVec3(base + OFFSET_BITANGENT)));

    dst.data[base + OFFSET_UV]     = src.data[base + OFFSET_UV];
    dst.data[base + OFFSET_UV + 1] = src.data[base + OFFSET_UV + 1];
}