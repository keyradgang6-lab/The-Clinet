package dev.nexus.render;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Batched world-space ESP renderer. Modules <i>queue</i> boxes / lines during their onRender3D hook and
 * the manager calls {@link #flush} once per frame, so even thousands of highlighted blocks cost only two
 * draw calls. Everything is drawn without depth test (visible through walls).
 */
public final class RenderUtil {
	public static final int RED = 0xFFFF2020;
	public static final int GREEN = 0xFF30E060;
	public static final int CYAN = 0xFF30D5FF;
	public static final int YELLOW = 0xFFFFD83A;
	public static final int ORANGE = 0xFFFF9020;
	public static final int PURPLE = 0xFFB050FF;
	public static final int WHITE = 0xFFFFFFFF;

	private static final List<double[]> BOXES = new ArrayList<>();
	private static final List<double[]> LINES = new ArrayList<>();
	/** Camera data for the current frame (set by flush's caller before modules queue). */
	public static Vec3d cameraPos = Vec3d.ZERO;
	public static Vec3d cameraLook = new Vec3d(0, 0, 1);

	private RenderUtil() {
	}

	public static void begin(Vec3d cam, Vec3d look) {
		cameraPos = cam;
		cameraLook = look;
		BOXES.clear();
		LINES.clear();
	}

	public static void box(Box b, int argb, boolean fill) {
		BOXES.add(new double[] {b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ, argb, fill ? 1 : 0});
	}

	public static void block(BlockPos p, int argb, boolean fill) {
		box(new Box(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 1, p.getZ() + 1), argb, fill);
	}

	public static void line(Vec3d a, Vec3d b, int argb) {
		LINES.add(new double[] {a.x, a.y, a.z, b.x, b.y, b.z, argb});
	}

	/** Line from the crosshair to the given world point (Wurst style tracer). */
	public static void tracer(Vec3d to, int argb) {
		Vec3d start = cameraPos.add(cameraLook.multiply(0.6));
		line(start, to, argb);
	}

	public static void flush(MatrixStack ms) {
		if (BOXES.isEmpty() && LINES.isEmpty()) return;
		Matrix4f m = ms.peek().getPositionMatrix();
		double cx = cameraPos.x, cy = cameraPos.y, cz = cameraPos.z;

		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.disableDepthTest();
		RenderSystem.disableCull();
		RenderSystem.setShader(GameRenderer::getPositionColorProgram);

		// ---- filled faces
		int fills = 0;
		for (double[] b : BOXES) if (b[7] > 0) fills++;
		if (fills > 0) {
			BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
			for (double[] b : BOXES) {
				if (b[7] <= 0) continue;
				int col = (int) b[6];
				int a = Math.max(18, ((col >>> 24) & 255) / 4);
				int c = (a << 24) | (col & 0xFFFFFF);
				fillBox(buf, m, (float) (b[0] - cx), (float) (b[1] - cy), (float) (b[2] - cz),
					(float) (b[3] - cx), (float) (b[4] - cy), (float) (b[5] - cz), c);
			}
			BufferRenderer.drawWithGlobalProgram(buf.end());
		}

		// ---- outlines + lines
		if (!BOXES.isEmpty() || !LINES.isEmpty()) {
			RenderSystem.lineWidth(2.0f);
			BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.DEBUG_LINES, VertexFormats.POSITION_COLOR);
			for (double[] b : BOXES) {
				outlineBox(buf, m, (float) (b[0] - cx), (float) (b[1] - cy), (float) (b[2] - cz),
					(float) (b[3] - cx), (float) (b[4] - cy), (float) (b[5] - cz), (int) b[6]);
			}
			for (double[] l : LINES) {
				int c = (int) l[6];
				buf.vertex(m, (float) (l[0] - cx), (float) (l[1] - cy), (float) (l[2] - cz)).color(c);
				buf.vertex(m, (float) (l[3] - cx), (float) (l[4] - cy), (float) (l[5] - cz)).color(c);
			}
			BufferRenderer.drawWithGlobalProgram(buf.end());
			RenderSystem.lineWidth(1.0f);
		}

		RenderSystem.enableCull();
		RenderSystem.enableDepthTest();
		RenderSystem.disableBlend();
		BOXES.clear();
		LINES.clear();
	}

	private static void v(BufferBuilder b, Matrix4f m, float x, float y, float z, int c) {
		b.vertex(m, x, y, z).color(c);
	}

	private static void fillBox(BufferBuilder b, Matrix4f m, float x1, float y1, float z1, float x2, float y2, float z2, int c) {
		v(b, m, x1, y1, z1, c); v(b, m, x2, y1, z1, c); v(b, m, x2, y1, z2, c); v(b, m, x1, y1, z2, c);
		v(b, m, x1, y2, z1, c); v(b, m, x1, y2, z2, c); v(b, m, x2, y2, z2, c); v(b, m, x2, y2, z1, c);
		v(b, m, x1, y1, z1, c); v(b, m, x1, y2, z1, c); v(b, m, x2, y2, z1, c); v(b, m, x2, y1, z1, c);
		v(b, m, x1, y1, z2, c); v(b, m, x2, y1, z2, c); v(b, m, x2, y2, z2, c); v(b, m, x1, y2, z2, c);
		v(b, m, x1, y1, z1, c); v(b, m, x1, y1, z2, c); v(b, m, x1, y2, z2, c); v(b, m, x1, y2, z1, c);
		v(b, m, x2, y1, z1, c); v(b, m, x2, y2, z1, c); v(b, m, x2, y2, z2, c); v(b, m, x2, y1, z2, c);
	}

	private static void outlineBox(BufferBuilder b, Matrix4f m, float x1, float y1, float z1, float x2, float y2, float z2, int c) {
		// bottom
		v(b, m, x1, y1, z1, c); v(b, m, x2, y1, z1, c);
		v(b, m, x2, y1, z1, c); v(b, m, x2, y1, z2, c);
		v(b, m, x2, y1, z2, c); v(b, m, x1, y1, z2, c);
		v(b, m, x1, y1, z2, c); v(b, m, x1, y1, z1, c);
		// top
		v(b, m, x1, y2, z1, c); v(b, m, x2, y2, z1, c);
		v(b, m, x2, y2, z1, c); v(b, m, x2, y2, z2, c);
		v(b, m, x2, y2, z2, c); v(b, m, x1, y2, z2, c);
		v(b, m, x1, y2, z2, c); v(b, m, x1, y2, z1, c);
		// pillars
		v(b, m, x1, y1, z1, c); v(b, m, x1, y2, z1, c);
		v(b, m, x2, y1, z1, c); v(b, m, x2, y2, z1, c);
		v(b, m, x2, y1, z2, c); v(b, m, x2, y2, z2, c);
		v(b, m, x1, y1, z2, c); v(b, m, x1, y2, z2, c);
	}
}
