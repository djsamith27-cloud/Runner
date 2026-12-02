package com.example.render

import android.opengl.GLES20

class TempleShader {
    val programId: Int
    val aPosition: Int
    val aNormal: Int
    val uMvpMatrix: Int
    val uModelMatrix: Int
    val uNormalMatrix: Int
    val uColor: Int
    val uEmissive: Int
    val uMetallic: Int
    val uRoughness: Int
    val uRimStrength: Int
    val uCameraPos: Int

    init {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        programId = GLES20.glCreateProgram().also { prog ->
            GLES20.glAttachShader(prog, vs)
            GLES20.glAttachShader(prog, fs)
            GLES20.glLinkProgram(prog)
        }
        aPosition = GLES20.glGetAttribLocation(programId, "aPosition")
        aNormal = GLES20.glGetAttribLocation(programId, "aNormal")
        uMvpMatrix = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
        uModelMatrix = GLES20.glGetUniformLocation(programId, "uModelMatrix")
        uNormalMatrix = GLES20.glGetUniformLocation(programId, "uNormalMatrix")
        uColor = GLES20.glGetUniformLocation(programId, "uColor")
        uEmissive = GLES20.glGetUniformLocation(programId, "uEmissive")
        uMetallic = GLES20.glGetUniformLocation(programId, "uMetallic")
        uRoughness = GLES20.glGetUniformLocation(programId, "uRoughness")
        uRimStrength = GLES20.glGetUniformLocation(programId, "uRimStrength")
        uCameraPos = GLES20.glGetUniformLocation(programId, "uCameraPos")
    }

    private fun compileShader(type: Int, code: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, code)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            uniform mat4 uModelMatrix;
            uniform mat3 uNormalMatrix;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            varying vec3 vWorldPos;
            varying vec3 vWorldNormal;
            void main() {
                vec4 worldPos = uModelMatrix * vec4(aPosition, 1.0);
                vWorldPos = worldPos.xyz;
                vWorldNormal = normalize(uNormalMatrix * aNormal);
                gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec3 uColor;
            uniform vec3 uEmissive;
            uniform float uMetallic;
            uniform float uRoughness;
            uniform float uRimStrength;
            uniform vec3 uCameraPos;
            varying vec3 vWorldPos;
            varying vec3 vWorldNormal;
            void main() {
                vec3 n = normalize(vWorldNormal);
                if (!gl_FrontFacing) n = -n;

                vec3 viewDir = normalize(uCameraPos - vWorldPos);
                float ndotv = max(dot(n, viewDir), 0.0001);

                // HemisphereLight(0xfff0d0, 0x5a3a1a, 0.9)
                float hemiFactor = 0.5 * n.y + 0.5;
                vec3 skyCol = vec3(1.0, 0.941, 0.816);
                vec3 gndCol = vec3(0.353, 0.227, 0.102);
                vec3 hemiLight = mix(gndCol, skyCol, hemiFactor) * 0.9;

                // Primary Sun DirectionalLight
                vec3 sunDir = normalize(vec3(5.0, 10.0, 5.0));
                float diffSun = max(dot(n, sunDir), 0.0);
                vec3 sunLight = vec3(1.0, 0.97, 0.92) * diffSun * 0.85;

                // Subtle front-left fill light to sculpt face mask, chest tiles, and chain
                vec3 fillDir = normalize(vec3(-3.0, 3.0, 8.0));
                float diffFill = max(dot(n, fillDir), 0.0);
                vec3 fillLight = vec3(0.85, 0.92, 0.82) * diffFill * 0.35;

                // Roughness-driven Blinn-Phong metallic specular + Fresnel sheen
                float shininess = mix(84.0, 10.0, clamp(uRoughness, 0.05, 1.0));
                vec3 halfSun = normalize(sunDir + viewDir);
                vec3 halfFill = normalize(fillDir + viewDir);
                float specSun = pow(max(dot(n, halfSun), 0.0001), shininess);
                float specFill = pow(max(dot(n, halfFill), 0.0001), shininess * 0.6);

                float fresnel = pow(max(1.0 - ndotv, 0.0001), 3.0);
                vec3 metalTint = mix(vec3(1.0, 0.98, 0.94), uColor * 1.35 + vec3(0.35), uMetallic);
                vec3 specular = metalTint * (specSun * 0.85 + specFill * 0.45) * (0.15 + uMetallic * 0.95);
                vec3 metalSheen = metalTint * fresnel * uMetallic * 0.42;

                // Golden-amber hero rim light around cape, hood, and armor edges
                float rim = pow(max(1.0 - ndotv, 0.0001), 3.2) * uRimStrength;
                vec3 rimLight = vec3(1.0, 0.80, 0.38) * rim;

                vec3 diffuseBase = uColor * mix(1.0, 0.72, uMetallic);
                vec3 litColor = diffuseBase * (hemiLight + sunLight + fillLight) + specular + metalSheen + rimLight + uEmissive;

                // Linear Fog(0xe8a85a, 25, 85)
                float dist = length(uCameraPos - vWorldPos);
                float fogFactor = clamp((dist - 25.0) / (85.0 - 25.0), 0.0, 1.0);
                vec3 fogColor = vec3(0.910, 0.659, 0.353);
                vec3 finalColor = mix(litColor, fogColor, fogFactor);

                gl_FragColor = vec4(finalColor, 1.0);
            }
        """
    }
}
