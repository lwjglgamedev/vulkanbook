#version 450
#extension GL_EXT_buffer_reference : require
#extension GL_EXT_shader_explicit_arithmetic_types_int64 : require

const uint FLOATS_PER_VERTEX = 14;
const uint FLOATS_PER_WEIGHT = 8;

const uint OFFSET_POSITION  = 0;
const uint OFFSET_NORMAL    = 3;
const uint OFFSET_TANGENT   = 6;
const uint OFFSET_BITANGENT = 9;
const uint OFFSET_UV        = 12;

layout (local_size_x = 32, local_size_y = 1, local_size_z = 1) in;

layout (std430, buffer_reference) buffer FloatBuf {
    float data[];
};

layout (std430, buffer_reference) buffer MatricesBuf {
    mat4 data[];
};

layout (push_constant) uniform Pc {
    FloatBuf srcBuf;
    FloatBuf weightsBuf;
    MatricesBuf jointsBuf;
    FloatBuf dstBuf;
    uint64_t srcBuffFloatSize;
} pc;

vec3 readVec3(uint index) {
    return vec3(pc.srcBuf.data[index], pc.srcBuf.data[index + 1], pc.srcBuf.data[index + 2]);
}

void writeVec3(uint index, vec3 value) {
    pc.dstBuf.data[index]     = value.x;
    pc.dstBuf.data[index + 1] = value.y;
    pc.dstBuf.data[index + 2] = value.z;
}

// normalize() is undefined for a zero vector, so leave those as zero
vec3 safeNormalize(vec3 v) {
    float lengthSquared = dot(v, v);
    return lengthSquared > 0.0 ? v * inversesqrt(lengthSquared) : vec3(0.0);
}

// Weighted blend of the four joint matrices. A vertex with no weights stays in bind pose.
mat4 skinMatrix(uint vertex) {
    uint base = vertex * FLOATS_PER_WEIGHT;
    mat4 skin = mat4(0.0);
    float total = 0.0;

    for (uint i = 0; i < 4; i++) {
        float weight = pc.weightsBuf.data[base + i];
        uint joint = uint(pc.weightsBuf.data[base + 4 + i]);
        skin += weight * pc.jointsBuf.data[joint];
        total += weight;
    }

    return total > 0.0 ? skin / total : mat4(1.0);
}

void main() {
    uint vertex = gl_GlobalInvocationID.x;

    // The dispatch is rounded up to a multiple of 32, so skip the extra invocations
    if (vertex >= uint(pc.srcBuffFloatSize) / FLOATS_PER_VERTEX) {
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

    pc.dstBuf.data[base + OFFSET_UV]     = pc.srcBuf.data[base + OFFSET_UV];
    pc.dstBuf.data[base + OFFSET_UV + 1] = pc.srcBuf.data[base + OFFSET_UV + 1];
}