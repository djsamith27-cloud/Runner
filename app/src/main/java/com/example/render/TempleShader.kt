package com.example.render

import android.opengl.GLES20

class TempleShader {
    val programId: Int
    val aPosition: Int
    val aNormal: Int
    val aTexCoord: Int
    val uMvpMatrix: Int
    val uModelMatrix: Int
    val uNormalMatrix: Int
    val uColor: Int
    val uEmissive: Int
    val uMetallic: Int
    val uRoughness: Int
    val uRimStrength: Int
    val uAlpha: Int
    val uHasTexture: Int
    val uTexture: Int
    val uCameraPos: Int
    val uFogColor: Int
    val uSkyColor: Int
    val uGroundColor: Int
    val uFogDensity: Int

    // Backdrop full-screen textured quad shader
    val backdropProgramId: Int
    val bdPos: Int
    val bdUv: Int
    val bdUvScale: Int
    val bdTexture: Int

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
        aTexCoord = GLES20.glGetAttribLocation(programId, "aTexCoord")
        uMvpMatrix = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
        uModelMatrix = GLES20.glGetUniformLocation(programId, "uModelMatrix")
        uNormalMatrix = GLES20.glGetUniformLocation(programId, "uNormalMatrix")
        uColor = GLES20.glGetUniformLocation(programId, "uColor")
        uEmissive = GLES20.glGetUniformLocation(programId, "uEmissive")
        uMetallic = GLES20.glGetUniformLocation(programId, "uMetallic")
        uRoughness = GLES20.glGetUniformLocation(programId, "uRoughness")
        uRimStrength = GLES20.glGetUniformLocation(programId, "uRimStrength")
        uAlpha = GLES20.glGetUniformLocation(programId, "uAlpha")
        uHasTexture = GLES20.glGetUniformLocation(programId, "uHasTexture")
        uTexture = GLES20.glGetUniformLocation(programId, "uTexture")
        uCameraPos = GLES20.glGetUniformLocation(programId, "uCameraPos")
        uFogColor = GLES20.glGetUniformLocation(programId, "uFogColor")
        uSkyColor = GLES20.glGetUniformLocation(programId, "uSkyColor")
        uGroundColor = GLES20.glGetUniformLocation(programId, "uGroundColor")
        uFogDensity = GLES20.glGetUniformLocation(programId, "uFogDensity")

        val bdVs = compileShader(GLES20.GL_VERTEX_SHADER, BACKDROP_VS)
        val bdFs = compileShader(GLES20.GL_FRAGMENT_SHADER, BACKDROP_FS)
        backdropProgramId = GLES20.glCreateProgram().also { prog ->
            GLES20.glAttachShader(prog, bdVs)
            GLES20.glAttachShader(prog, bdFs)
            GLES20.glLinkProgram(prog)
        }
        bdPos = GLES20.glGetAttribLocation(backdropProgramId, "aPos")
        bdUv = GLES20.glGetAttribLocation(backdropProgramId, "aUv")
        bdUvScale = GLES20.glGetUniformLocation(backdropProgramId, "uUvScale")
        bdTexture = GLES20.glGetUniformLocation(backdropProgramId, "uTexture")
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
            attribute vec2 aTexCoord;
            varying vec3 vWorldPos;
            varying vec3 vWorldNormal;
            varying vec2 vTexCoord;
            void main() {
                vec4 worldPos = uModelMatrix * vec4(aPosition, 1.0);
                vWorldPos = worldPos.xyz;
                vWorldNormal = normalize(uNormalMatrix * aNormal);
                vTexCoord = aTexCoord;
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
            uniform float uAlpha;
            uniform float uHasTexture;
            uniform sampler2D uTexture;
            uniform vec3 uCameraPos;
            uniform vec3 uFogColor;
            uniform vec3 uSkyColor;
            uniform vec3 uGroundColor;
            uniform float uFogDensity;
            varying vec3 vWorldPos;
            varying vec3 vWorldNormal;
            varying vec2 vTexCoord;
            void main() {
                vec3 n = normalize(vWorldNormal);
                if (!gl_FrontFacing) n = -n;

                vec3 viewDir = normalize(uCameraPos - vWorldPos);
                float ndotv = max(dot(n, viewDir), 0.0001);

                vec3 texSample = uHasTexture > 0.5 ? texture2D(uTexture, vTexCoord).rgb : vec3(1.0);
                float grain = sin(vWorldPos.x * 19.0 + vWorldPos.z * 17.0) * cos(vWorldPos.y * 23.0) * 0.035;
                vec3 rawCol = uColor * texSample;
                vec3 baseCol = clamp(rawCol + vec3(grain * (1.0 - uMetallic * 0.4) * (1.0 - uHasTexture * 0.7)), 0.0, 1.0);

                float hemiFactor = 0.5 * n.y + 0.5;
                vec3 hemiLight = mix(uGroundColor, uSkyColor, hemiFactor) * 0.95;

                vec3 sunDir = normalize(vec3(5.0, 10.0, 5.0));
                float diffSun = max(dot(n, sunDir), 0.0);
                vec3 sunLight = uSkyColor * diffSun * 0.88;

                vec3 fillDir = normalize(vec3(-3.0, 3.0, 8.0));
                float diffFill = max(dot(n, fillDir), 0.0);
                vec3 fillLight = mix(uSkyColor, vec3(0.9, 0.95, 0.9), 0.5) * diffFill * 0.36;

                vec3 refl = reflect(-viewDir, n);
                float envFactor = clamp(refl.y * 0.5 + 0.5, 0.0, 1.0);
                vec3 envReflect = mix(uGroundColor * 0.85, uSkyColor * 1.15, envFactor);
                float horizonBand = pow(max(1.0 - abs(refl.y), 0.0001), 4.0);
                envReflect += uFogColor * horizonBand * 0.45;

                float shininess = mix(96.0, 10.0, clamp(uRoughness, 0.05, 1.0));
                vec3 halfSun = normalize(sunDir + viewDir);
                vec3 halfFill = normalize(fillDir + viewDir);
                float specSun = pow(max(dot(n, halfSun), 0.0001), shininess);
                float specFill = pow(max(dot(n, halfFill), 0.0001), shininess * 0.6);

                float fresnel = pow(max(1.0 - ndotv, 0.0001), 3.0);
                vec3 metalTint = mix(vec3(1.0, 0.98, 0.94), baseCol * 1.35 + vec3(0.32), uMetallic);
                vec3 specular = metalTint * (specSun * 0.95 + specFill * 0.48) * (0.15 + uMetallic * 0.95);
                vec3 metalEnv = envReflect * baseCol * uMetallic * (0.55 + fresnel * 0.65);

                float rim = pow(max(1.0 - ndotv, 0.0001), 3.0) * uRimStrength;
                vec3 rimLight = mix(uFogColor, uSkyColor, 0.5) * rim;

                vec3 diffuseBase = baseCol * mix(1.0, 0.48, uMetallic);
                vec3 litColor = diffuseBase * (hemiLight + sunLight + fillLight) + specular + metalEnv + rimLight + uEmissive;

                float dist = length(uCameraPos - vWorldPos);
                float fogFactor = clamp((dist - 24.0) / 62.0, 0.0, 1.0) * uFogDensity;
                vec3 finalColor = mix(litColor, uFogColor, fogFactor);

                gl_FragColor = vec4(finalColor, uAlpha);
            }
        """

        private const val BACKDROP_VS = """
            attribute vec2 aPos;
            attribute vec2 aUv;
            uniform vec2 uUvScale;
            varying vec2 vUv;
            void main() {
                vUv = (aUv - 0.5) * uUvScale + 0.5;
                gl_Position = vec4(aPos, 0.999, 1.0);
            }
        """

        private const val BACKDROP_FS = """
            precision mediump float;
            uniform sampler2D uTexture;
            varying vec2 vUv;
            void main() {
                gl_FragColor = texture2D(uTexture, vUv);
            }
        """
    }
}
