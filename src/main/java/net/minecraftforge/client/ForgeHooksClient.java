package net.minecraftforge.client;

import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.resources.model.IBakedModel;

/**
 * Stub. The real method applies perspective transforms for
 * IPerspectiveAwareModel; vanilla 1.8.9 models are handled by ItemRenderer
 * itself, so returning the model unchanged preserves rendering.
 */
public class ForgeHooksClient {
    public ForgeHooksClient() {
    }

    public static IBakedModel handleCameraTransforms(IBakedModel model,
                                                     ItemCameraTransforms.TransformType cameraTransformType) {
        return model;
    }
}
