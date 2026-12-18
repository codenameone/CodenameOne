# Python twin of 3d-graphics-java-009.
from java.com.codename1.gpu import Material
from java.com.codename1.gpu.shader import ShaderMaterial, ShaderNode
from java.com.codename1.gpu.shaders import Noise


def snippet():
    # tag::3d-graphics-java-009[]
    # Wet stone: noise bumps, glossy where the noise says puddle.
    p = ShaderNode.worldPos().xz().mul(0.6)
    wet = ShaderNode.smoothstep(0.55, 0.62, Noise.fbm(p.mul(0.4), 3))
    stone = (ShaderMaterial()
            .set(ShaderMaterial.Hook.NORMAL, ShaderNode.mix(Noise.bumpNormal(p, 4, 0.6),
                    ShaderNode.vec3(0.0, 0.0, 1.0), wet))
            .set(ShaderMaterial.Hook.ROUGHNESS, ShaderNode.mix(ShaderNode.f(0.85),
                    ShaderNode.f(0.08), wet)))
    ground = Material(Material.Type.PBR).setShader(stone)
    # end::3d-graphics-java-009[]
