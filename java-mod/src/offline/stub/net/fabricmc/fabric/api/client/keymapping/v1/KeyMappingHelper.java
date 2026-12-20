package net.fabricmc.fabric.api.client.keymapping.v1;

/** Offline only: the real one reads a field that Fabric opens up at load time, which does not happen without the loader. */
public final class KeyMappingHelper {
	private KeyMappingHelper() { }
	public static com.mojang.blaze3d.platform.InputConstants.Key getBoundKeyOf(net.minecraft.client.KeyMapping k) {
		try { var f = net.minecraft.client.KeyMapping.class.getDeclaredField("key"); f.setAccessible(true); return (com.mojang.blaze3d.platform.InputConstants.Key) f.get(k); } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
	}
}
