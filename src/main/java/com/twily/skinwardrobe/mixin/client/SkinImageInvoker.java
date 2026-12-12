package com.twily.skinwardrobe.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(SkinTextureDownloader.class)
public interface SkinImageInvoker {
    @Invoker("processLegacySkin")
    static NativeImage skinwardrobe$normalize(NativeImage image, String source) {
        throw new AssertionError();
    }
}
