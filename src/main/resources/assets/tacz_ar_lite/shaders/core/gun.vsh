#version 150
#moj_import <light.glsl>
#moj_import <fog.glsl>

// UV1 is a fixed geometry slot in the private VAO. Overlay and light come from the batch.
in vec3 Position;
in vec2 UV0;
in float UV1;
in vec3 Normal;

// One translation + basis address per slot, seven vec4s per visible transform.
layout(std140) uniform Poses {
    vec4 lanes[1024];
};

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat3 IViewRotMat;
uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform int FogShape;
uniform int SlotBase;
uniform int PartStride;

out float vertexDistance;
out vec4 vertexColor;
out vec4 lightMapColor;
out vec4 overlayColor;
out vec2 texCoord0;
out vec4 normal;

void main() {
    vec4 slot = lanes[SlotBase + int(UV1) + gl_InstanceID * PartStride];
    int i = int(slot.w);
    mat4 pose = mat4(lanes[i], lanes[i+1], lanes[i+2], vec4(slot.xyz, lanes[i+3].w));
    mat3 normals = mat3(lanes[i+3].xyz, lanes[i+4].xyz, lanes[i+5].xyz);
    vec4 p = pose * vec4(Position, 1.0);
    // Match NEW_ENTITY's signed normalized byte encoding after the normal transform.
    vec3 n = trunc(clamp(normals * Normal, -1.0, 1.0) * 127.0) / 127.0;
    ivec4 coords = ivec4(lanes[i+6]);
    gl_Position = ProjMat * ModelViewMat * p;
    normal = ProjMat * ModelViewMat * vec4(n, 0.0);
    vertexDistance = fog_distance(ModelViewMat, IViewRotMat * p.xyz, FogShape);
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, n, vec4(1.0, 1.0, 1.0, lanes[i+4].w));
    texCoord0 = UV0;
    overlayColor = texelFetch(Sampler1, coords.xy, 0);
    lightMapColor = texelFetch(Sampler2, coords.zw / 16, 0);
}
