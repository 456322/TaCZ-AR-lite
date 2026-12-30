package dev.taczarlite;

/** Private GL 4.0 transform stage. No changes to the shader pack or its resource reload. */
final class FeedbackShader {
    private FeedbackShader() {}

    static final String SOURCE = """
        #version 400 core
        layout(location=0) in vec3 a;
        layout(location=1) in vec3 b;
        layout(location=2) in vec3 c;
        layout(location=3) in vec3 d;
        layout(location=4) in vec4 ab;
        layout(location=5) in vec4 cd;
        layout(location=6) in uint slot;
        struct Pose { mat4 model; uvec4 meta; };
        layout(std140) uniform Poses { Pose poses[128]; };
        flat out uvec4 streamData[14];

        vec3 unitVector(vec3 n) {
            precise float len = sqrt(n.x*n.x + n.y*n.y + n.z*n.z);
            return len == 0.0 ? vec3(0.0) : n * (1.0 / len);
        }
        uint packBytes(vec3 n) {
            uvec3 q = uvec3(ivec3(n * 127.0)) & 255u;
            return q.x | (q.y << 8u) | (q.z << 16u);
        }
        vec3 positionOf(mat4 m, vec3 p) {
            precise vec3 r = m[0].xyz*p.x + (m[1].xyz*p.y + (m[2].xyz*p.z + m[3].xyz));
            return r;
        }
        void main() {
            mat4 model = poses[slot].model;
            uvec4 meta = poses[slot].meta;
            precise vec3 p0 = positionOf(model,a);
            precise vec3 p1 = positionOf(model,b);
            precise vec3 p2 = positionOf(model,c);
            precise vec3 p3 = positionOf(model,d);
            precise vec3 n = unitVector(cross(p2-p0,p3-p1));
            precise vec2 s = ab.zw-ab.xy;
            precise vec2 t = cd.xy-ab.xy;
            precise float det = s.x*t.y-t.x*s.y;
            precise float scale = det == 0.0 ? 1.0 : 1.0/det;
            precise vec3 tangent = unitVector(scale * (t.y*(p1-p0)-s.y*(p2-p0)));
            precise vec3 bitangent = unitVector(scale * (-t.x*(p1-p0)+s.x*(p2-p0)));
            uint hand = dot(bitangent,cross(tangent,n)) < 0.0 ? 129u : 127u;
            uint packedT = packBytes(tangent) | (hand << 24u);
            precise vec2 center = (ab.xy+ab.zw+cd.xy+cd.zw)*0.25;
            uvec2 mid = floatBitsToUint(center);
            // Word 10 starts with the item ID. MidUV and tangent begin at bytes 42 and 50.
            uvec4 tail = uvec4(meta.w | (mid.x << 16u), (mid.x >> 16u) | (mid.y << 16u),
                                (mid.y >> 16u) | (packedT << 16u), packedT >> 16u);
            uvec2 extra = uvec2(packBytes(n), meta.z);
            streamData[0] = uvec4(floatBitsToUint(p0), 0xffffffffu);
            streamData[1] = uvec4(floatBitsToUint(ab.xy), meta.xy);
            streamData[2] = uvec4(extra, tail.xy);
            streamData[3] = uvec4(tail.zw, floatBitsToUint(p1.xy));
            streamData[4] = uvec4(floatBitsToUint(p1.z), 0xffffffffu, floatBitsToUint(ab.zw));
            streamData[5] = uvec4(meta.xy, extra);
            streamData[6] = tail;
            streamData[7] = uvec4(floatBitsToUint(p2), 0xffffffffu);
            streamData[8] = uvec4(floatBitsToUint(cd.xy), meta.xy);
            streamData[9] = uvec4(extra, tail.xy);
            streamData[10] = uvec4(tail.zw, floatBitsToUint(p3.xy));
            streamData[11] = uvec4(floatBitsToUint(p3.z), 0xffffffffu, floatBitsToUint(cd.zw));
            streamData[12] = uvec4(meta.xy, extra);
            streamData[13] = tail;
            gl_Position = vec4(0.0, 0.0, 0.0, 1.0);
        }
        """;
}
