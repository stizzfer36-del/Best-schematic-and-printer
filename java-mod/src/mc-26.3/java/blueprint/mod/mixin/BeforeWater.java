package blueprint.mod.mixin;

import blueprint.mod.GhostDraw;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the ghost just before water and glass, so it can be seen through them. When the game moved that place, the ghost is drawn after the pass instead (GhostDraw), rather than the game not starting. Only reads the open pass; changes nothing of the game. */
@Mixin(LevelRenderer.class)
abstract class BeforeWater {
	@Inject(method = "executeClassicTransparency", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V", ordinal = 1), require = 0)
	private void blueprintmod$ghost(ChunkSectionsToRender chunks, FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass, CallbackInfo ci) { GhostDraw.beforeWater(pass); }
}
