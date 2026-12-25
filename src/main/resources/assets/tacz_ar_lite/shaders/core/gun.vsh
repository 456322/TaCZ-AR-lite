#version 150
#moj_import <light.glsl>
#moj_import <fog.glsl>

// UV1 is a scalar bone index in the private VAO. Overlay and light come from the batch.
in vec3 Position;
in vec2 UV0;
in float UV1;
in vec3 Normal;

struct Bone {
    mat4 pose;
    mat3 normals;
    ivec4 overlayLight;
};
layout(std140) uniform Poses {
    Bone bone[128];
};

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat3 IViewRotMat;
uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform int FogShape;
uniform int PartBase;
uniform int PartStride;

out float vertexDistance;
out vec4 vertexColor;
out vec4 lightMapColor;
out vec4 overlayColor;
out vec2 texCoord0;
out vec4 normal;

void main() {
    int i = PartBase + int(UV1) + gl_InstanceID * PartStride;
    vec4 p = bone[i].pose * vec4(Position, 1.0);
    // Match NEW_ENTITY's signed normalized byte encoding after the normal transform.
    vec3 n = trunc(clamp(bone[i].normals * Normal, -1.0, 1.0) * 127.0) / 127.0;
    ivec4 coords = bone[i].overlayLight;
    gl_Position = ProjMat * ModelViewMat * p;
    normal = ProjMat * ModelViewMat * vec4(n, 0.0);
    vertexDistance = fog_distance(ModelViewMat, IViewRotMat * p.xyz, FogShape);
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, n, vec4(1.0));
    texCoord0 = UV0;
    overlayColor = texelFetch(Sampler1, coords.xy, 0);
    lightMapColor = texelFetch(Sampler2, coords.zw / 16, 0);
}
