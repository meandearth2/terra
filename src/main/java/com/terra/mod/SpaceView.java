package com.terra.mod;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.*;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

/** Free flight between real-scale stars and planets. Positions are in km, separate from the Minecraft world. */
@Mod.EventBusSubscriber(modid = "terra", value = Dist.CLIENT)
public final class SpaceView {
    @Mod.EventBusSubscriber(modid = "terra", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        @SubscribeEvent public static void shaders(RegisterShadersEvent e) throws IOException {
            e.registerShader(new ShaderInstance(e.getResourceProvider(), new ResourceLocation("terra", "planet"),
                    DefaultVertexFormat.POSITION), s -> shader = s);
        }
    }

    private static final double AU = 1.496e8, LY = 9.4607e12;
    private static ShaderInstance shader;
    private static double[][] pos;
    private static double[] radius;
    private static double[] me;
    private static double speed = 2000; // km per second
    private static long last;
    private static int target = -1;

    static boolean active() { return ClientSpace.here == -2 && Minecraft.getInstance().level != null; }

    // ---- where everything is ----

    private static void build() {
        if (pos != null) return;
        int n = Universe.BODIES.size();
        pos = new double[n][3];
        radius = new double[n];
        double years = (Instant.now().getEpochSecond() - 946728000L) / (365.25 * 86400); // since J2000
        // Solar System: distance (AU), period (years), longitude in 2000, radius (km)
        Map<String, double[]> sol = Map.of(
                "Mercury", new double[]{0.387, 0.2408, 252, 2440}, "Venus", new double[]{0.723, 0.6152, 182, 6052},
                "Earth", new double[]{1, 1, 100, 6371}, "Mars", new double[]{1.524, 1.881, 355, 3390},
                "Jupiter", new double[]{5.203, 11.86, 34, 69911}, "Saturn", new double[]{9.537, 29.45, 50, 58232},
                "Uranus", new double[]{19.19, 84.02, 314, 25362}, "Neptune", new double[]{30.07, 164.8, 305, 24622});
        // published orbit sizes in AU for the other systems, in the order the planets are listed
        Map<String, double[]> orbits = Map.ofEntries(
                Map.entry("Proxima Centauri", new double[]{0.0485, 1.49, 0.029}), Map.entry("Alpha Centauri A", new double[]{1.5}),
                Map.entry("Barnard's Star", new double[]{0.023, 0.027, 0.019, 0.038}), Map.entry("Wolf 359", new double[]{0.02}),
                Map.entry("Lalande 21185", new double[]{0.079, 2.9}), Map.entry("BL Ceti", new double[]{0.5}),
                Map.entry("Epsilon Eridani", new double[]{3.5, 40}), Map.entry("Lacaille 9352", new double[]{0.068, 0.12, 0.2}),
                Map.entry("Ross 128", new double[]{0.05}), Map.entry("Struve 2398 B", new double[]{0.07, 0.13}),
                Map.entry("Groombridge 34 A", new double[]{0.072, 5.4}), Map.entry("Epsilon Indi A", new double[]{28}),
                Map.entry("Tau Ceti", new double[]{0.133, 0.243, 0.538, 1.33}), Map.entry("GJ 1061", new double[]{0.021, 0.035, 0.054}),
                Map.entry("YZ Ceti", new double[]{0.016, 0.022, 0.029}), Map.entry("Luyten's Star", new double[]{0.091, 0.036}),
                Map.entry("Teegarden's Star", new double[]{0.026, 0.046, 0.079}),
                Map.entry("TRAPPIST-1", new double[]{0.0115, 0.0158, 0.0223, 0.0293, 0.0385, 0.0469, 0.0619}));
        int[] count = new int[Universe.STARS.size()];
        for (int i = 0; i < n; i++) {
            Universe.Body b = Universe.BODIES.get(i);
            Universe.Star s = Universe.STARS.get(b.star());
            double ra = s.ra() / 24 * Math.PI * 2, dec = Math.toRadians(s.dec());
            double[] p = {s.ly() * LY * Math.cos(dec) * Math.cos(ra), s.ly() * LY * Math.sin(dec), s.ly() * LY * Math.cos(dec) * Math.sin(ra)};
            if (b.kind() == Universe.Kind.STAR) {
                String t = s.type();
                radius[i] = b.name().equals("Sun") ? 696000 : t.startsWith("white") ? 6000 : t.startsWith("M") ? 130000
                        : t.startsWith("K") ? 500000 : t.startsWith("A") ? 1190000 : t.startsWith("F") ? 1400000 : 750000;
            } else if (b.name().equals("Moon")) { // listed right after Earth
                radius[i] = 1737;
                p = pos[i - 1].clone();
                p[2] += 384400;
            } else {
                double[] k = sol.get(b.name());
                double au, angle;
                if (b.star() == 0 && k != null) {
                    au = k[0];
                    angle = Math.toRadians(k[2] + 360 * years / k[1]);
                    radius[i] = k[3];
                } else {
                    double[] o = orbits.get(s.name());
                    au = o != null && count[b.star()] < o.length ? o[count[b.star()]] : 0.1 * (count[b.star()] + 1);
                    angle = count[b.star()] * 2.4;
                    radius[i] = b.kind() == Universe.Kind.GAS ? 70000 : b.kind() == Universe.Kind.ICE_GIANT ? 25000 : 6371 * Math.sqrt(b.gravity());
                }
                count[b.star()]++;
                p[0] += au * AU * Math.cos(angle);
                p[2] += au * AU * Math.sin(angle);
            }
            pos[i] = p;
        }
    }

    private static double[] from, to;
    private static double progress;
    private static final double[] velocity = new double[3];

    /** Glide to a body and stop with most of its day side in view. The first call places you there at once. */
    static void goTo(int i) {
        build();
        target = i;
        double[] sun = sunDir(i);
        Vector3f side = new Vector3f((float) sun[0], (float) sun[1], (float) sun[2]).rotateY(0.5f);
        double d = radius[i] * (Universe.BODIES.get(i).name().equals("Saturn") ? 7 : 3.5);
        double[] end = {side.x * d, side.y * d, side.z * d};
        speed = radius[i];
        java.util.Arrays.fill(velocity, 0);
        if (me == null) {
            me = new double[]{pos[i][0] + end[0], pos[i][1] + end[1], pos[i][2] + end[2]};
            face(-end[0], -end[1], -end[2], 1);
            return;
        }
        from = new double[]{me[0] - pos[i][0], me[1] - pos[i][1], me[2] - pos[i][2]};
        to = end;
        progress = 0;
    }

    private static void face(double x, double y, double z, float amount) {
        var p = Minecraft.getInstance().player;
        if (p == null) return;
        float yaw = (float) Math.toDegrees(Math.atan2(-x, z));
        float pitch = (float) -Math.toDegrees(Math.asin(y / Math.sqrt(x * x + y * y + z * z)));
        p.setYRot(Mth.rotLerp(amount, p.getYRot(), yaw));
        p.setXRot(Mth.lerp(amount, p.getXRot(), pitch));
        p.yRotO = p.getYRot();
        p.xRotO = p.getXRot();
    }

    /** One frame of a glide: the distance shrinks by ratios, so both near and far parts feel smooth. */
    private static void glide(double dt) {
        progress = Math.min(1, progress + dt / 3.0);
        double s = progress * progress * (3 - 2 * progress);
        double a = Math.sqrt(from[0] * from[0] + from[1] * from[1] + from[2] * from[2]);
        double b = Math.sqrt(to[0] * to[0] + to[1] * to[1] + to[2] * to[2]);
        double d = a * Math.pow(b / a, s);
        double[] dir = new double[3];
        for (int k = 0; k < 3; k++) dir[k] = from[k] / a * (1 - s) + to[k] / b * s;
        double len = Math.max(1e-9, Math.sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]));
        for (int k = 0; k < 3; k++) me[k] = pos[target][k] + dir[k] / len * d;
        face(-dir[0], -dir[1], -dir[2], (float) Math.min(1, dt * 6));
        if (progress >= 1) from = null;
    }

    private static double[] sunDir(int i) {
        Universe.Body b = Universe.BODIES.get(i);
        double[] out = {0.5, 0.25, 0.83};
        for (int j = 0; j < pos.length; j++) {
            Universe.Body s = Universe.BODIES.get(j);
            if (j != i && s.star() == b.star() && s.kind() == Universe.Kind.STAR)
                out = new double[]{pos[j][0] - pos[i][0], pos[j][1] - pos[i][1], pos[j][2] - pos[i][2]};
        }
        double l = Math.sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2]);
        return new double[]{out[0] / l, out[1] / l, out[2] / l};
    }

    private static double distance(int i) {
        double x = pos[i][0] - me[0], y = pos[i][1] - me[1], z = pos[i][2] - me[2];
        return Math.sqrt(x * x + y * y + z * z);
    }

    // ---- textures ----

    private static final Map<String, Integer> TEXTURES = new HashMap<>();

    private static final Map<String, Boolean> HEIGHTS = new HashMap<>();

    static void forget() {
        HEIGHTS.clear();
        TEXTURES.values().forEach(TextureUtil::releaseTextureId);
        TEXTURES.clear();
    }

    private static int upload(int w, int h, int[] argb) {
        int id = TextureUtil.generateTextureId(), levels = 31 - Integer.numberOfLeadingZeros(Math.max(w, h));
        TextureUtil.prepareImage(id, levels, w, h);
        GlStateManager._bindTexture(id);
        try (NativeImage img = new NativeImage(w, h, false)) {
            for (int i = 0; i < w * h; i++) {
                int c = argb[i];
                img.setPixelRGBA(i % w, i / w, 0xFF000000 | c & 0x00FF00 | (c & 0xFF) << 16 | (c >> 16 & 0xFF));
            }
            img.upload(0, 0, 0, false);
        }
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        return id;
    }

    private static int image(String key, BufferedImage img) {
        return TEXTURES.computeIfAbsent(key, k -> {
            int w = img.getWidth(), h = img.getHeight();
            // grey images: read raw values, so Java does not gamma-convert them
            if (img.getRaster().getNumBands() == 1 && img.getColorModel().getNumColorComponents() == 1) {
                int[] g = img.getRaster().getSamples(0, 0, w, h, 0, (int[]) null);
                for (int i = 0; i < g.length; i++) g[i] *= 0x010101;
                return upload(w, h, g);
            }
            return upload(w, h, img.getRGB(0, 0, w, h, null, 0, w));
        });
    }

    private static int black() { return TEXTURES.computeIfAbsent("black", k -> upload(2, 1, new int[2])); }

    private static int named(String name) {
        Integer id = TEXTURES.get(name);
        if (id != null) return id;
        return Universe.read(name).map(img -> image(name, img)).orElseGet(SpaceView::black);
    }

    private static int surface(int i) {
        String name = Universe.fileName(Universe.BODIES.get(i));
        Integer id = TEXTURES.get(name);
        if (id != null) return id;
        var img = Universe.read(name);
        if (img.isPresent()) return image(name, img.get());
        int[] m = Universe.surfaceMap(i);
        int h = (int) Math.round(Math.sqrt(m.length / 2.0));
        int made = upload(h * 2, h, m);
        TEXTURES.put(name, made);
        return made;
    }

    private static int clouds(int i) {
        String name = Universe.fileName(Universe.BODIES.get(i)) + "_clouds";
        Integer id = TEXTURES.get(name);
        if (id != null) return id;
        var img = Universe.read(name);
        if (img.isPresent() && !img.get().getColorModel().hasAlpha()) return image(name, img.get());
        int[] m = Universe.cloudMap(i).clone();
        int h = (int) Math.round(Math.sqrt(m.length / 2.0));
        for (int k = 0; k < m.length; k++) m[k] *= 0x010101;
        int made = upload(h * 2, h, m);
        TEXTURES.put(name, made);
        return made;
    }

    // ---- drawing ----

    private static void quad() {
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        b.vertex(0, 0, 0).endVertex();
        b.vertex(1, 0, 0).endVertex();
        b.vertex(1, 1, 0).endVertex();
        b.vertex(0, 1, 0).endVertex();
        BufferUploader.drawWithShader(b.end());
    }

    private static void begin() {
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(() -> shader);
    }

    private static void end() {
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    /** center is relative to the camera, in planet radii. rect is the part of the screen to cover. */
    private static void body(int i, Vector3f center, float[] rect, float pixelAngle, float mode) {
        Universe.Body b = Universe.BODIES.get(i);
        shader.safeGetUniform("Rect").set(rect[0], rect[1], rect[2], rect[3]);
        shader.safeGetUniform("Center").set(center.x, center.y, center.z);
        shader.safeGetUniform("PixelAngle").set(pixelAngle);
        double[] sun = sunDir(i);
        shader.safeGetUniform("SunDir").set((float) sun[0], (float) sun[1], (float) sun[2]);
        double[] air = Universe.air(b);
        for (int k = 0; k < 2; k++) {
            int c = air == null ? 0 : (int) air[k];
            if (mode == 2) c = b.note().startsWith("M") ? 0xFF7A5A : b.note().startsWith("K") ? 0xFFB060
                    : b.note().startsWith("G") ? 0xFFE680 : 0xDDE8FF;
            shader.safeGetUniform(k == 0 ? "AirIn" : "AirOut").set((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f,
                    (c & 255) / 255f, air == null ? 0f : (float) air[2 + k]);
        }
        boolean earth = b.kind() == Universe.Kind.EARTH, bump = false;
        float t = air == null ? 1f : 1f - (float) air[2];
        if (earth) shader.safeGetUniform("Trans").set(0.65f, 0.52f, 0.45f);
        else if (b.kind() == Universe.Kind.MARS) shader.safeGetUniform("Trans").set(0.45f, 0.45f, 0.45f);
        else shader.safeGetUniform("Trans").set(t, t, t);
        if (mode == 1) {
            String name = Universe.fileName(b);
            bump = !earth && HEIGHTS.computeIfAbsent(name, k -> Universe.read(k + "_height").isPresent());
            RenderSystem.setShaderTexture(0, surface(i));
            RenderSystem.setShaderTexture(1, clouds(i));
            RenderSystem.setShaderTexture(2, b.name().equals("Saturn") ? named("saturn_rings") : earth ? named("earth_land") : bump ? named(name + "_height") : black());
            RenderSystem.setShaderTexture(3, b.name().equals("Saturn") ? named("saturn_ering") : b.name().equals("Saturn") ? named("saturn_ering") : earth ? named("earth_aurora") : black());
        }
        shader.safeGetUniform("Flags").set(mode, bump ? b.name().equals("Mercury") ? 0.002f : 0.007f : 0f, earth ? 1f : 0f, b.name().equals("Saturn") ? 1f : 0f);
        shader.safeGetUniform("Spin").set((float) ((System.currentTimeMillis() % 3_600_000) / 3_600_000.0));
        quad();
    }

    private static void view(Vector3f fwd, Vector3f right, Vector3f up) {
        shader.safeGetUniform("Fwd").set(fwd.x, fwd.y, fwd.z);
        shader.safeGetUniform("Rgt").set(right.x, right.y, right.z);
        shader.safeGetUniform("Upv").set(up.x, up.y, up.z);
    }

    /** The planet preview in the star map: same renderer as in flight. cx, cy, across are in GUI pixels. */
    static void preview(GuiGraphics g, int i, int cx, int cy, int across, double yaw) {
        if (shader == null) return;
        build();
        g.flush();
        var win = Minecraft.getInstance().getWindow();
        float w = win.getGuiScaledWidth(), h = win.getGuiScaledHeight();
        double[] s = sunDir(i);
        // look at the body from a little to the side of the sun
        Vector3f toEye = new Vector3f((float) s[0], (float) s[1], (float) s[2]).rotateY((float) (0.45 + yaw * Math.PI * 2));
        Vector3f fwd = new Vector3f(toEye).negate();
        Vector3f right = new Vector3f(fwd).cross(0, 1, 0).normalize(), up = new Vector3f(right).cross(fwd);
        float dist = 60, ty = h / across / dist * 2, tx = ty * w / h;
        // shift the picture so the body lands at cx, cy
        float ox = cx / w * 2 - 1, oy = 1 - cy / h * 2;
        right.mul(tx);
        up.mul(ty);
        Vector3f aim = new Vector3f(fwd).sub(new Vector3f(right).mul(ox)).sub(new Vector3f(up).mul(oy));
        begin();
        view(aim, right, up);
        body(i, new Vector3f(fwd).mul(dist), new float[]{-1, -1, 1, 1}, 2 * ty / win.getHeight(),
                Universe.BODIES.get(i).kind() == Universe.Kind.STAR ? 2 : 1);
        end();
    }

    @SubscribeEvent public static void draw(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || !active() || shader == null) return;
        build();
        Minecraft mc = Minecraft.getInstance();
        if (me == null) goTo(Universe.BODIES.stream().map(Universe.Body::name).toList().indexOf("Earth"));
        Camera cam = e.getCamera();
        move(cam);
        float m00 = e.getProjectionMatrix().m00(), m11 = e.getProjectionMatrix().m11();
        Vector3f fwd = new Vector3f(cam.getLookVector()), up = new Vector3f(cam.getUpVector()), right = new Vector3f(cam.getLeftVector()).negate();
        float pixel = 2f / m11 / mc.getWindow().getHeight();
        begin();
        view(fwd, new Vector3f(right).div(m00), new Vector3f(up).div(m11));
        shader.safeGetUniform("Rect").set(-1f, -1f, 1f, 1f);
        shader.safeGetUniform("Flags").set(0f, 0f, 0f, 0f);
        quad();

        bodies(me, fwd, right, up, m00, m11, pixel, -1, null);
        end();
    }

    private static void bodies(double[] eye, Vector3f fwd, Vector3f right, Vector3f up, float m00, float m11,
                               float pixel, int skip, Vector3f zenith) {
        Integer[] order = new Integer[pos.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, (a, b) -> Double.compare(away(eye, b), away(eye, a))); // far first
        for (int i : order) {
            if (i == skip) continue;
            boolean star = Universe.BODIES.get(i).kind() == Universe.Kind.STAR;
            double d = away(eye, i), real = Math.asin(Math.min(1, radius[i] / d));
            boolean near = d < 200 * AU;
            if (!star && !near) continue;
            double angle = Math.max(real, pixel * (star ? 2.0 : 0.8)); // never smaller than a dot
            double k = 1 / Math.sin(angle); // distance in shown radii
            Vector3f c = new Vector3f((float) ((pos[i][0] - eye[0]) / d * k), (float) ((pos[i][1] - eye[1]) / d * k),
                    (float) ((pos[i][2] - eye[2]) / d * k));
            if (zenith != null && c.dot(zenith) < -0.1f * c.length()) continue; // below the horizon
            float x = c.dot(right), y = c.dot(up), z = c.dot(fwd);
            float reach = star ? 4f : Universe.BODIES.get(i).name().equals("Saturn") ? 6.3f : 1.1f;
            float[] rect = {-1, -1, 1, 1};
            if (k > reach * 3) { // small on screen: only cover the pixels it needs
                if (z <= 0) continue;
                float rx = reach * 1.6f / z * m00, ry = reach * 1.6f / z * m11, sx = x / z * m00, sy = y / z * m11;
                if (sx - rx > 1 || sx + rx < -1 || sy - ry > 1 || sy + ry < -1) continue;
                rect = new float[]{sx - rx, sy - ry, sx + rx, sy + ry};
            }
            // planets only a few pixels wide are drawn as plain dots, so their big textures are not loaded yet
            body(i, c, rect, pixel, star || real < pixel * 3 ? 2 : 1);
        }
    }

    private static double away(double[] eye, int i) {
        double x = pos[i][0] - eye[0], y = pos[i][1] - eye[1], z = pos[i][2] - eye[2];
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** The sky while you stand on a surface. Drawn right after Minecraft's sky, so the ground covers it. */
    @SubscribeEvent public static void surfaceSky(RenderLevelStageEvent e) {
        int here = ClientSpace.here;
        Minecraft mc = Minecraft.getInstance();
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY || here < 0 || mc.level == null || shader == null) return;
        Universe.Body b = Universe.BODIES.get(here);
        if (b.kind() == Universe.Kind.STAR) return;
        build();
        // the main thing in the sky: Earth from the Moon, otherwise the sun. It sits 40 degrees up in the north.
        double[] s = sunDir(here);
        Vector3f main = new Vector3f((float) s[0], (float) s[1], (float) s[2]);
        if (b.name().equals("Moon")) main.set((float) (pos[here - 1][0] - pos[here][0]),
                (float) (pos[here - 1][1] - pos[here][1]), (float) (pos[here - 1][2] - pos[here][2])).normalize();
        Quaternionf turn = new Quaternionf().rotationTo(new Vector3f(0, 0.643f, -0.766f), main);
        Vector3f zenith = new Vector3f(0, 1, 0).rotate(turn);
        double[] eye = {pos[here][0] + zenith.x * radius[here], pos[here][1] + zenith.y * radius[here],
                pos[here][2] + zenith.z * radius[here]};
        Camera cam = e.getCamera();
        float m00 = e.getProjectionMatrix().m00(), m11 = e.getProjectionMatrix().m11();
        Vector3f fwd = new Vector3f(cam.getLookVector()).rotate(turn), up = new Vector3f(cam.getUpVector()).rotate(turn),
                right = new Vector3f(cam.getLeftVector()).negate().rotate(turn);
        float pixel = 2f / m11 / mc.getWindow().getHeight();
        begin();
        view(fwd, new Vector3f(right).div(m00), new Vector3f(up).div(m11));
        if (Universe.air(b) == null) { // no air: black space all day
            shader.safeGetUniform("Rect").set(-1f, -1f, 1f, 1f);
            shader.safeGetUniform("Flags").set(0f, 0f, 0f, 0f);
            quad();
        }
        bodies(eye, fwd, right, up, m00, m11, pixel, here, zenith);
        end();
    }

    /** Minecraft's clouds would cover the planets, so Universe worlds have none. */
    @Mod.EventBusSubscriber(modid = "terra", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Sky {
        @SubscribeEvent public static void effects(RegisterDimensionSpecialEffectsEvent e) {
            e.register(new ResourceLocation("terra", "tall"), new DimensionSpecialEffects.OverworldEffects() {
                @Override public float getCloudHeight() {
                    return ClientSpace.here == -3 ? super.getCloudHeight() : Float.NaN;
                }
            });
        }
    }

    // ---- flying ----

    private static void move(Camera cam) {
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - last) / 1e9);
        last = now;
        if (mc.screen != null) return;
        var o = mc.options;
        int f = (o.keyUp.isDown() ? 1 : 0) - (o.keyDown.isDown() ? 1 : 0);
        int r = (o.keyRight.isDown() ? 1 : 0) - (o.keyLeft.isDown() ? 1 : 0);
        int u = (o.keyJump.isDown() ? 1 : 0) - (o.keyShift.isDown() ? 1 : 0);
        if (f != 0 || r != 0 || u != 0) from = null; // any key takes back control
        if (from != null) glide(dt);
        Vector3f look = cam.getLookVector(), left = cam.getLeftVector(), up = cam.getUpVector();
        double[] want = {look.x * f - left.x * r + up.x * u, look.y * f - left.y * r + up.y * u, look.z * f - left.z * r + up.z * u};
        double nearest = Double.MAX_VALUE; // slow down automatically close to a surface
        for (int i = 0; i < pos.length; i++) nearest = Math.min(nearest, distance(i) - radius[i]);
        double actual = Math.min(speed, Math.max(1, nearest * 1.2)), ease = 1 - Math.exp(-dt * 6);
        for (int k = 0; k < 3; k++) {
            velocity[k] += (want[k] * actual - velocity[k]) * ease;
            me[k] += velocity[k] * dt;
        }
        for (int i = 0; i < pos.length; i++) { // do not fly inside anything
            double d = distance(i), min = radius[i] * 1.015;
            if (d < min) for (int k = 0; k < 3; k++) me[k] = pos[i][k] + (me[k] - pos[i][k]) * (min / Math.max(d, 1));
        }
    }

    /** The body closest to the crosshair. */
    private static int aimed() {
        Vec3 look = Minecraft.getInstance().player.getLookAngle();
        int best = -1;
        double score = Math.cos(Math.toRadians(5));
        for (int i = 0; i < pos.length; i++) {
            double c = ((pos[i][0] - me[0]) * look.x + (pos[i][1] - me[1]) * look.y + (pos[i][2] - me[2]) * look.z) / distance(i);
            if (c > score) { score = c; best = i; }
        }
        return best;
    }

    private static String length(double km) {
        return km > LY / 10 ? String.format("%.2f ly", km / LY) : km > AU / 10 ? String.format("%.2f AU", km / AU)
                : String.format("%,.0f km", km);
    }

    @SubscribeEvent public static void scroll(InputEvent.MouseScrollingEvent e) {
        if (!active()) return;
        speed = Math.max(0.1, Math.min(10 * LY, speed * Math.pow(1.6, e.getScrollDelta())));
        e.setCanceled(true);
    }

    @SubscribeEvent public static void key(InputEvent.Key e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.getAction() != GLFW.GLFW_PRESS || mc.screen != null || mc.player == null || ClientSpace.here == -3) return;
        if (active() && me != null) {
            if (e.getKey() == GLFW.GLFW_KEY_G && aimed() >= 0) goTo(aimed());
            if (e.getKey() == GLFW.GLFW_KEY_N) ClientSpace.open();
            if (e.getKey() == GLFW.GLFW_KEY_H && target >= 0) Net.sendTravel(target); // down to the block surface
        } else if (e.getKey() == GLFW.GLFW_KEY_H && ClientSpace.here >= -1) Net.sendTravel(-1); // back to space
    }

    @SubscribeEvent public static void still(MovementInputUpdateEvent e) {
        if (!active()) return;
        var in = e.getInput();
        in.forwardImpulse = in.leftImpulse = 0;
        in.up = in.down = in.left = in.right = in.jumping = in.shiftKeyDown = false;
    }

    @SubscribeEvent public static void noHand(RenderHandEvent e) {
        if (active()) e.setCanceled(true);
    }

    @SubscribeEvent public static void hud(RenderGuiEvent.Post e) {
        if (!active() || me == null || Minecraft.getInstance().screen != null) return;
        GuiGraphics g = e.getGuiGraphics();
        var font = Minecraft.getInstance().font;
        int look = aimed(), h = g.guiHeight();
        g.drawString(font, "Speed " + length(Math.sqrt(velocity[0] * velocity[0] + velocity[1] * velocity[1] + velocity[2] * velocity[2]))
                + "/s   (limit " + length(speed) + "/s, scroll)", 8, h - 62, 0xC0C8E0);
        if (look >= 0) g.drawString(font, Universe.BODIES.get(look).name() + "  " + length(distance(look) - radius[look])
                + "   [G] go", g.guiWidth() / 2 + 8, h / 2 + 6, 0xFFDD55);
        g.drawString(font, "WASD/Space/Shift fly  [N] star map  [H] land on " + (target < 0 ? "-" : Universe.BODIES.get(target).name()),
                8, 8, 0x808AA8);
    }
}
