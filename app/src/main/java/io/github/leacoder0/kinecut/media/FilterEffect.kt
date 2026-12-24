package io.github.leacoder0.kinecut.media

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import io.github.leacoder0.kinecut.assets.FilterKind

/**
 * A colour filter or lens effect, active between [startUs] and [endUs] on the composition
 * timeline (outside that range it's a passthrough). One shader covers every [FilterKind].
 */
@UnstableApi
class FilterEffect(
    private val kind: FilterKind,
    private val intensity: Float,
    private val startUs: Long = 0,
    private val endUs: Long = Long.MAX_VALUE,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram =
        Program(useHdr, kind.ordinal, intensity.coerceIn(0f, 1f), startUs, endUs)

    private class Program(useHdr: Boolean, private val mode: Int, private val intensity: Float, private val startUs: Long, private val endUs: Long) :
        BaseGlShaderProgram(useHdr, 1) {
        private val program = try {
            GlProgram(VERTEX, FRAGMENT)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }

        init {
            program.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            program.setFloatsUniform("uTexel", floatArrayOf(1f / inputWidth, 1f / inputHeight))
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                program.use()
                program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                program.setIntUniform("uMode", if (presentationTimeUs in startUs until endUs) mode else -1)
                program.setFloatUniform("uIntensity", intensity)
                program.setFloatUniform("uTime", presentationTimeUs / 1_000_000f)
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        override fun release() {
            super.release()
            try {
                program.delete()
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }
    }

    private companion object {
        const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vUv;
void main() {
  gl_Position = aFramePosition;
  vUv = aFramePosition.xy * 0.5 + 0.5;
}
"""

        // Mode numbers are FilterKind ordinals.
        const val FRAGMENT = """
precision highp float;
uniform sampler2D uTexSampler;
uniform int uMode;
uniform float uIntensity;
uniform float uTime;
uniform vec2 uTexel;
varying vec2 vUv;

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }

vec3 blur(vec2 uv, float r) {
  vec3 acc = vec3(0.0);
  for (int x = -2; x <= 2; x++)
    for (int y = -2; y <= 2; y++)
      acc += texture2D(uTexSampler, uv + vec2(float(x), float(y)) * uTexel * r).rgb;
  return acc / 25.0;
}

void main() {
  vec4 src = texture2D(uTexSampler, vUv);
  vec3 c = src.rgb;
  vec3 o = c;
  if (uMode == 0) { o = vec3(luma(c)); }
  else if (uMode == 1) { float l = luma(c); o = vec3(l * 1.07, l * 0.74, l * 0.43) + vec3(0.08, 0.05, 0.0); }
  else if (uMode == 2) { o = c * vec3(1.12, 1.0, 0.84); }
  else if (uMode == 3) { o = c * vec3(0.86, 1.0, 1.16); }
  else if (uMode == 4) { float l = luma(c); o = mix(c, vec3(l), 0.35) * vec3(1.08, 0.98, 0.8) + vec3(0.06, 0.04, 0.0); o = mix(o, vec3(0.5), 0.12); }
  else if (uMode == 5) { float l = luma(c); o = clamp(mix(vec3(l), c, 1.6), 0.0, 1.0); o = (o - 0.5) * 1.1 + 0.5; }
  else if (uMode == 6) { o = mix(c, vec3(0.62), 0.28) + vec3(0.03, 0.02, 0.05); }
  else if (uMode == 7) { float l = luma(c); l = smoothstep(0.08, 0.92, l); o = vec3(l); }
  else if (uMode == 8) { float l = luma(c); o = mix(vec3(0.0, 0.55, 0.6), vec3(1.0, 0.2, 0.75), l) * (0.35 + l); }
  else if (uMode == 9) { o = 1.0 - c; }
  else if (uMode == 10) { o = blur(vUv, 3.0); }
  else if (uMode == 11) { float d = distance(vUv, vec2(0.5)); o = c * smoothstep(0.85, 0.3, d); }
  else if (uMode == 12) { vec2 cells = vec2(64.0, 64.0 * uTexel.x / uTexel.y); vec2 uv = (floor(vUv * cells) + 0.5) / cells; o = texture2D(uTexSampler, uv).rgb; }
  else if (uMode == 13) {
    float t = floor(uTime * 12.0);
    float band = step(0.85, hash(vec2(floor(vUv.y * 24.0), t)));
    float shift = (hash(vec2(t, 3.1)) - 0.5) * 0.06 * band + 0.004;
    o = vec3(texture2D(uTexSampler, vUv + vec2(shift, 0.0)).r, c.g, texture2D(uTexSampler, vUv - vec2(shift, 0.0)).b);
  }
  else if (uMode == 14) { float n = hash(vUv * 1000.0 + fract(uTime * 7.0)) - 0.5; o = c + n * 0.18; }
  else if (uMode == 15) { float s = 0.82 + 0.18 * step(0.5, fract(vUv.y / (uTexel.y * 4.0))); o = c * s; }
  else if (uMode == 16) { vec2 uv = vec2(vUv.x < 0.5 ? vUv.x : 1.0 - vUv.x, vUv.y); o = texture2D(uTexSampler, uv).rgb; }
  if (uMode >= 0) o = mix(c, clamp(o, 0.0, 1.0), uIntensity);
  gl_FragColor = vec4(o, src.a);
}
"""
    }
}
