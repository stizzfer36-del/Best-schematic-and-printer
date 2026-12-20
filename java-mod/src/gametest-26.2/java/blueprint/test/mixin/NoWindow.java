package blueprint.test.mixin;

import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Test games draw as usual but never open their window. BP_SHOW=1 shows it. 26.2 makes the window hidden and shows it once, when the game is built. */
@Mixin(Minecraft.class)
abstract class NoWindow {
	@Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwShowWindow(J)V", remap = false))
	private void blueprinttest$stayHidden(long window) { if ("1".equals(System.getenv("BP_SHOW"))) GLFW.glfwShowWindow(window); }
}
