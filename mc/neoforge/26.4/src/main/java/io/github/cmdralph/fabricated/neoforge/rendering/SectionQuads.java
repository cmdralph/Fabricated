package io.github.cmdralph.fabricated.neoforge.rendering;

import java.util.function.Consumer;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.QuadInstance;

import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.client.renderer.v1.sprite.FabricTextureAtlas;
import net.fabricmc.fabric.api.client.renderer.v1.sprite.SpriteFinder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.data.AtlasIds;
import net.neoforged.neoforge.client.model.quad.BakedColors;
import net.neoforged.neoforge.client.model.quad.BakedNormals;

/**
 * Puts the quads Fabric's renderer finishes for a chunk section into NeoForge's section buffers. Those take a
 * {@link BakedQuad} (positions, texture coordinates and the per-vertex colours NeoForge added) with a
 * {@link QuadInstance} (the light of each vertex, a brightness and a tint), through the output the section compiler gives
 * every block: a Fabric quad is already lit, shaded and tinted by the renderer, with its positions in the section's
 * coordinates, so it becomes a baked quad whose vertex colours are the quad's, and an instance with the quad's light,
 * full brightness and no tint. As for NeoForge's own quads, the baked quad's positions are the block's own and the
 * block's place in the section is handed to the output (the section buffer packs only that place, and shares one baked
 * quad between the blocks that draw the same).
 *
 * <p>One is made for each block drawn this way, so its instance and sprite finder are only touched by the one thread
 * compiling that block's section.
 */
public final class SectionQuads implements Consumer<MutableQuadView> {
	private final BlockQuadOutput output;
	private final float x;
	private final float y;
	private final float z;
	private final QuadInstance instance = new QuadInstance();
	private SpriteFinder sprites;

	/** @param x the block's place in the section (what the renderer added to the quads' positions), likewise {@code y} and {@code z} */
	public SectionQuads(BlockQuadOutput output, float x, float y, float z) {
		this.output = output;
		this.x = x;
		this.y = y;
		this.z = z;
	}

	@Override
	public void accept(MutableQuadView quad) {
		if (sprites == null) sprites = ((FabricTextureAtlas) Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS)).spriteFinder();
		TextureAtlasSprite sprite = sprites.find(quad);
		// The tint is in the vertex colours already (the renderer multiplied it in), and the light is the quad's own, so the
		// quad claims no light emission of its own (a quad that is emissive has full light at each vertex).
		BakedQuad.MaterialInfo material = new BakedQuad.MaterialInfo(sprite, quad.chunkLayer(), quad.itemRenderType(), quad.itemGlintRenderType(),
				quad.itemGlintSpecialRenderType(), -1, quad.shadeDirectionOverride(), 0, true);
		BakedQuad baked = new BakedQuad(position(quad, 0), position(quad, 1), position(quad, 2), position(quad, 3),
				UVPair.pack(quad.u(0), quad.v(0)), UVPair.pack(quad.u(1), quad.v(1)), UVPair.pack(quad.u(2), quad.v(2)), UVPair.pack(quad.u(3), quad.v(3)),
				quad.lightFace(), material, BakedNormals.UNSPECIFIED, BakedColors.of(quad.color(0), quad.color(1), quad.color(2), quad.color(3)));
		for (int vertex = 0; vertex < 4; vertex++) instance.setLightCoords(vertex, quad.lightmap(vertex));
		output.put(x, y, z, baked, instance);
	}

	private Vector3f position(MutableQuadView quad, int vertex) {
		return new Vector3f(quad.x(vertex) - x, quad.y(vertex) - y, quad.z(vertex) - z);
	}
}
