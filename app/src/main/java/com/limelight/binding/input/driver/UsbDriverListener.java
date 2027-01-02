package com.limelight.binding.input.driver;

public interface UsbDriverListener {
    void reportControllerState(int controllerId, int buttonFlags,
                               float leftStickX, float leftStickY,
                               float rightStickX, float rightStickY,
                               float leftTrigger, float rightTrigger);
    void reportControllerMotion(int controllerId, byte motionType, float motionX, float motionY, float motionZ);

    void deviceRemoved(AbstractController controller);
    void deviceAdded(AbstractController controller);

    /** The driver claims the USB device of this name (UsbDevice.getDeviceName) but does not drive it (the player refused it, or it could not be opened): it stays with Android. */
    default void deviceLeftToAndroid(String usbName) {}
}
