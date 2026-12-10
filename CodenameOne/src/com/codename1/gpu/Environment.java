/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.gpu;

/// The atmosphere every draw is shaded in: fog, the sky and ground colours that
/// light a surface from above and below, and how the result is exposed and
/// tone mapped to the display.
///
/// A default environment changes nothing: no fog, the light's own ambient
/// colour and no tone mapping, so a scene that never sets one renders exactly
/// as before. Set it with `GraphicsDevice.setEnvironment`, or
/// `GameView.getEnvironment()` in a game.
///
/// ```java
/// GameView view = new GameView() {
///     protected void update(double deltaSeconds) {
///     }
/// };
/// view.getEnvironment()
///         .setFog(0xffa9b3ba, 0.035f, 0.08f)
///         .setHemisphere(0xff9fb4c8, 0xff4a4036)
///         .setToneMapping(true)
///         .setExposure(1.1f);
/// ```
///
/// Fog is exponential squared in distance from the eye, thinned with height by
/// `heightFalloff`, so a valley fills with haze while a rooftop stays clear. It
/// applies to every material type except `Material.Type.SKYBOX`.
public final class Environment {
    private int fogColor = 0xff808080;
    private float fogDensity;
    private float fogHeightFalloff;
    private float fogBaseHeight;
    private int skyColor;
    private int groundColor;
    private boolean hemisphere;
    private boolean toneMapping;
    private float exposure = 1f;
    private boolean sky;
    private int zenithColor;
    private int horizonColor;
    private int sunColor;
    private float cloudCover;
    private int version;
    private Texture environmentMap;
    /// The most point or spot lights one draw shades.
    public static final int MAX_LOCAL_LIGHTS = 4;
    /// Floats per local light in `packLocalLights`: four vec4.
    public static final int LOCAL_LIGHT_FLOATS = 16;
    private final float[] localLights = new float[MAX_LOCAL_LIGHTS * LOCAL_LIGHT_FLOATS];
    private int localLightCount;

    /// Turns fog on. A density of 0 turns it off.
    ///
    /// #### Parameters
    ///
    /// - `color`: the colour of the fog, as ARGB
    ///
    /// - `density`: how thick it is, per world unit; a surface `1 / density`
    ///   units away is about 63% fog
    ///
    /// - `heightFalloff`: how quickly it thins with height above
    ///   `setFogBaseHeight`, per world unit; 0 is the same thickness everywhere
    ///
    /// #### Returns
    ///
    /// this environment for chaining
    public Environment setFog(int color, float density, float heightFalloff) {
        this.fogColor = color;
        this.fogDensity = Math.max(0f, density);
        this.fogHeightFalloff = Math.max(0f, heightFalloff);
        version++;
        return this;
    }

    /// Sets the height at which fog is at its full density; it thins above it.
    ///
    /// #### Parameters
    ///
    /// - `y`: the world height
    ///
    /// #### Returns
    ///
    /// this environment for chaining
    public Environment setFogBaseHeight(float y) {
        this.fogBaseHeight = y;
        version++;
        return this;
    }

    /// Lights surfaces with a sky colour from above and a ground colour from
    /// below, blended by the surface normal, in place of the light's flat
    /// ambient colour. It is what gives an outdoor scene its shape in shadow.
    ///
    /// #### Parameters
    ///
    /// - `sky`: the colour that lights upward facing surfaces, as ARGB
    ///
    /// - `ground`: the colour that lights downward facing surfaces, as ARGB
    ///
    /// #### Returns
    ///
    /// this environment for chaining
    public Environment setHemisphere(int sky, int ground) {
        this.skyColor = sky;
        this.groundColor = ground;
        this.hemisphere = true;
        version++;
        return this;
    }

    /// Goes back to the light's own flat ambient colour.
    ///
    /// #### Returns
    ///
    /// this environment for chaining
    public Environment clearHemisphere() {
        this.hemisphere = false;
        version++;
        return this;
    }

    /// Maps shaded colours through a filmic (ACES) curve, so bright light rolls
    /// off instead of clipping to white. Lit and physically based materials
    /// are affected; unlit ones, sprites and the sky are not.
    ///
    /// #### Parameters
    ///
    /// - `toneMapping`: true to tone map
    ///
    /// #### Returns
    ///
    /// this environment for chaining
    public Environment setToneMapping(boolean toneMapping) {
        this.toneMapping = toneMapping;
        version++;
        return this;
    }

    /// Scales the light reaching the camera before it is tone mapped.
    ///
    /// #### Parameters
    ///
    /// - `exposure`: the multiplier, 1 for none
    ///
    /// #### Returns
    ///
    /// this environment for chaining
    public Environment setExposure(float exposure) {
        this.exposure = Math.max(0f, exposure);
        version++;
        return this;
    }

    /// Paints `Material.Type.SKYBOX` surfaces as an open sky: a gradient from
    /// the horizon to the zenith, the sun where the light comes from with a
    /// glow around it, and soft clouds. Draw it on a large sphere around the
    /// camera, seen from inside; it is computed per pixel from the view
    /// direction, so it needs no texture and has no seams.
    ///
    /// #### Parameters
    ///
    /// - `zenith`: the colour straight up, as ARGB
    ///
    /// - `horizon`: the colour at the horizon, as ARGB; match it to the fog
    ///   colour so distant geometry melts into the sky
    ///
    /// - `sun`: the colour of the sun disc and its glow, as ARGB; black for none
    ///
    /// - `clouds`: how much of the sky is cloud, from 0 to 1
    ///
    /// #### Returns
    ///
    /// this environment for chaining
    public Environment setSky(int zenith, int horizon, int sun, float clouds) {
        this.zenithColor = zenith;
        this.horizonColor = horizon;
        this.sunColor = sun;
        this.cloudCover = Math.max(0f, Math.min(1f, clouds));
        this.sky = true;
        version++;
        return this;
    }

    /// Goes back to drawing `Material.Type.SKYBOX` surfaces in their own colour
    /// and texture.
    ///
    /// #### Returns
    ///
    /// this environment for chaining
    public Environment clearSky() {
        this.sky = false;
        version++;
        return this;
    }

    /// Returns true if skybox surfaces are painted as an open sky.
    public boolean isSky() {
        return sky;
    }

    /// Returns the sky colour straight up, as ARGB.
    public int getZenithColor() {
        return zenithColor;
    }

    /// Returns the sky colour at the horizon, as ARGB.
    public int getHorizonColor() {
        return horizonColor;
    }

    /// Returns the colour of the sun in the sky, as ARGB.
    public int getSunColor() {
        return sunColor;
    }

    /// Returns how much of the sky is cloud, from 0 to 1.
    public float getCloudCover() {
        return cloudCover;
    }

    /// Returns the fog colour as ARGB.
    public int getFogColor() {
        return fogColor;
    }

    /// Returns the fog density per world unit, 0 when there is no fog.
    public float getFogDensity() {
        return fogDensity;
    }

    /// Returns how quickly fog thins with height, per world unit.
    public float getFogHeightFalloff() {
        return fogHeightFalloff;
    }

    /// Returns the height at which fog is at its full density.
    public float getFogBaseHeight() {
        return fogBaseHeight;
    }

    /// Returns true if fog is on.
    public boolean isFog() {
        return fogDensity > 0f;
    }

    /// Returns true if surfaces are lit by the sky and ground colours.
    public boolean isHemisphere() {
        return hemisphere;
    }

    /// Returns the sky colour as ARGB.
    public int getSkyColor() {
        return skyColor;
    }

    /// Returns the ground colour as ARGB.
    public int getGroundColor() {
        return groundColor;
    }

    /// Returns true if shaded colours are tone mapped.
    public boolean isToneMapping() {
        return toneMapping;
    }

    /// Returns the exposure multiplier.
    public float getExposure() {
        return exposure;
    }

    /// Sets the environment map image based lighting reads, baked by
    /// `EnvironmentMaps.fromSky` or `EnvironmentMaps.fromImage`. With one set,
    /// lit materials take their ambient light from it along their normal
    /// instead of from the flat ambient or the hemisphere, and `PBR` materials
    /// reflect it, sharply when smooth and blurred when rough -- the single
    /// largest step from "computer graphics" to a believable scene.
    ///
    /// #### Parameters
    ///
    /// - `map`: the baked map, or null to go back to the ambient colours
    ///
    /// #### Returns
    ///
    /// this environment for chaining
    public Environment setEnvironmentMap(Texture map) {
        this.environmentMap = map;
        version++;
        return this;
    }

    /// Returns the environment map set with `setEnvironmentMap`, or null.
    public Texture getEnvironmentMap() {
        return environmentMap;
    }

    /// Returns true if an environment map is set.
    public boolean isEnvironmentMap() {
        return environmentMap != null;
    }

    /// Returns a number that changes whenever a setting does, so a backend can
    /// tell that a shader variant or a uniform it cached is stale.
    public int getVersion() {
        return version;
    }

    /// Removes every point and spot light.
    ///
    /// #### Returns
    ///
    /// this environment
    public Environment clearLocalLights() {
        if (localLightCount != 0) {
            localLightCount = 0;
            version++;
        }
        return this;
    }

    /// Adds a point light: light from a point in every direction, falling off
    /// as `1 / distance^decay` and, when `range` is above 0, smoothly to
    /// nothing at `range` -- three.js's punctual light model. Lights beyond
    /// `MAX_LOCAL_LIGHTS` are ignored. Point and spot lights shade lit
    /// materials other than custom `ShaderMaterial`s and cast no shadows.
    ///
    /// #### Parameters
    ///
    /// - `x`: world x
    ///
    /// - `y`: world y
    ///
    /// - `z`: world z
    ///
    /// - `rgb`: the colour, 0xRRGGBB
    ///
    /// - `intensity`: brightness; with decay 2, the brightness at one unit
    ///
    /// - `range`: the distance where the light ends, or 0 for none
    ///
    /// - `decay`: how fast it dims with distance; 2 is physical, 0 is none
    ///
    /// #### Returns
    ///
    /// true if the light was added
    public boolean addPointLight(float x, float y, float z, int rgb, float intensity, float range, float decay) {
        return addLocalLight(x, y, z, rgb, intensity, range, decay, 0f, -1f, 0f, -2f, -1f);
    }

    /// Adds a spot light: a point light limited to a cone around a direction,
    /// full inside `innerAngle` and fading to nothing at `outerAngle`.
    ///
    /// #### Parameters
    ///
    /// - `x`: world x
    ///
    /// - `y`: world y
    ///
    /// - `z`: world z
    ///
    /// - `dirX`: the direction the cone points, x
    ///
    /// - `dirY`: direction y
    ///
    /// - `dirZ`: direction z
    ///
    /// - `rgb`: the colour, 0xRRGGBB
    ///
    /// - `intensity`: brightness
    ///
    /// - `range`: the distance where the light ends, or 0 for none
    ///
    /// - `decay`: how fast it dims with distance
    ///
    /// - `outerAngle`: half angle of the cone's edge, radians
    ///
    /// - `innerAngle`: half angle of the fully lit core, radians
    ///
    /// #### Returns
    ///
    /// true if the light was added
    public boolean addSpotLight(float x, float y, float z, float dirX, float dirY, float dirZ, int rgb,
            float intensity, float range, float decay, float outerAngle, float innerAngle) {
        float len = (float) Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
        if (len == 0f) {
            return false;
        }
        float cosOuter = (float) Math.cos(outerAngle);
        // smoothstep is undefined when both edges meet
        float cosInner = Math.max((float) Math.cos(Math.min(innerAngle, outerAngle)), cosOuter + 0.0001f);
        return addLocalLight(x, y, z, rgb, intensity, range, decay, dirX / len, dirY / len, dirZ / len,
                cosOuter, cosInner);
    }

    private boolean addLocalLight(float x, float y, float z, int rgb, float intensity, float range, float decay,
            float dx, float dy, float dz, float cosOuter, float cosInner) {
        if (localLightCount >= MAX_LOCAL_LIGHTS || intensity <= 0f) {
            return false;
        }
        float[] l = localLights;
        int o = localLightCount * LOCAL_LIGHT_FLOATS;
        l[o] = x;
        l[o + 1] = y;
        l[o + 2] = z;
        l[o + 3] = Math.max(0f, range);
        l[o + 4] = ((rgb >> 16) & 0xff) / 255f * intensity;
        l[o + 5] = ((rgb >> 8) & 0xff) / 255f * intensity;
        l[o + 6] = (rgb & 0xff) / 255f * intensity;
        l[o + 7] = Math.max(0f, decay);
        l[o + 8] = dx;
        l[o + 9] = dy;
        l[o + 10] = dz;
        l[o + 11] = cosOuter;
        l[o + 12] = cosInner;
        l[o + 13] = 0f;
        l[o + 14] = 0f;
        l[o + 15] = 0f;
        if (localLightCount == 0) {
            version++;
        }
        localLightCount++;
        return true;
    }

    /// Returns how many point and spot lights are set.
    ///
    /// #### Returns
    ///
    /// the count, at most `MAX_LOCAL_LIGHTS`
    public int getLocalLightCount() {
        return localLightCount;
    }

    /// For a backend: writes every local light slot, `MAX_LOCAL_LIGHTS` times
    /// `LOCAL_LIGHT_FLOATS` floats, as four vec4 per light: position and
    /// range; colour times intensity and decay; spot direction and the cosine
    /// of the outer angle; the cosine of the inner angle. Unused slots have no
    /// colour and a cone that is never undefined, so they shade nothing and a
    /// shader may always sum all of them.
    ///
    /// #### Parameters
    ///
    /// - `out`: the destination
    ///
    /// - `offset`: where to start writing
    public void packLocalLights(float[] out, int offset) {
        int used = localLightCount * LOCAL_LIGHT_FLOATS;
        System.arraycopy(localLights, 0, out, offset, used);
        for (int i = used; i < localLights.length; i++) {
            int lane = i % LOCAL_LIGHT_FLOATS;
            out[offset + i] = lane == 11 ? -2f : lane == 12 ? -1f : 0f;
        }
    }

    /// Returns the part of the shader variant key that depends on this
    /// environment: whether fog, hemisphere lighting, tone mapping, the
    /// open sky and the environment map are on.
    /// Values such as the fog colour are uniforms and are not part of it.
    public String getShaderKey() {
        return (isFog() ? "F" : "f") + (hemisphere ? "H" : "h") + (toneMapping ? "T" : "t")
                + (sky ? "K" : "k") + (environmentMap != null ? "E" : "") + (localLightCount > 0 ? "P" : "");
    }
}
