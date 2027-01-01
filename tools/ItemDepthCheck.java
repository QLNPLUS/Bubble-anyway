package com.bubbleanyway.client;

/** Keep item geometry in the selected bubble's own depth lane. */
public final class ItemDepthCheck {
    public static void main(String[] args) {
        float plane = BubbleItemDepth.PRE_ITEM_Z;
        // renderItem(..., extraZ=0) contributes +150 for both flat and 3D models.
        // Check the entire conservative model depth range under the shared transform.
        for (int layer = -100; layer <= 100; layer++) {
            for (int z = -24; z <= 24; z++) {
                float finalZ = layer + plane + (150 + z) * BubbleItemDepth.SCALE;
                if (!(layer < finalZ && finalZ < layer+1))
                    throw new AssertionError("Model depth escaped layer: " + finalZ);
            }
        }
        if (plane + 150 * BubbleItemDepth.SCALE != BubbleItemDepth.CENTER)
            throw new AssertionError("Vanilla GUI item translation not canceled");
        System.out.println("Model depth lanes: 9849 positions pass.");
    }
}
