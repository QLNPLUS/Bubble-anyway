package com.bubbleanyway.client;

/** Shared item-depth lane for the two adapters that use Sightplane's filled panel.
 * The native GUI model is 16 units; even a model spanning +/- 24 depth units
 * remains safely ahead of its own panel and behind the next bubble at z+1.
 * X, Y, model normals, and the authored icon size are not changed.
 */
final class BubbleItemDepth {
    static final float CENTER = 0.5F;
    static final float SCALE = 1.0F / 64.0F;
    // GuiGraphics applies +150 to both flat and 3D models. Its extra-Z
    // argument affects 3D models only. Pre-compensate the common translation
    // in the compressed lane rather than trying to classify the item twice.
    static final int CANCEL_GUI_ITEM_Z = -150;
    static final float PRE_ITEM_Z = CENTER + CANCEL_GUI_ITEM_Z * SCALE;

    private BubbleItemDepth() {}
}
