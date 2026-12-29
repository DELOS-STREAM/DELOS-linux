/**
 * Created by Karim Mreisi.
 */

package com.limelight.binding.input.virtual_controller.keyboard;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import com.limelight.shell.side.PlatformSide;
import com.limelight.utils.DelosToast;
import com.limelight.utils.ToastKind;
import com.limelight.utils.DeviceVibrator;

import com.limelight.binding.input.ActiveKeyboardInput;
import com.limelight.GameMenu;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.input.virtual_controller.OscGeometry;
import com.limelight.nvstream.StreamConnection;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.utils.KeyConfigHelper;
import com.limelight.utils.KeyMapper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class KeyBoardController {

    public enum ControllerMode {
        Active,
        MoveButtons,
        ResizeButtons,
        DisableEnableButtons
    }

    public boolean shown = false;

    private static final boolean _PRINT_DEBUG_INFORMATION = false;

    private final StreamConnection conn;
    private final Context context;
    private final Handler handler;

    private FrameLayout frame_layout = null;

    ControllerMode currentMode = ControllerMode.Active;

    private Map<Integer, Runnable> keyEventRunnableMap = new HashMap<>();

    private Button buttonConfigure = null;
    private Button buttonClearAll = null;
    private Button buttonAddKeys = null;

    private Vibrator vibrator;
    private List<keyBoardVirtualControllerElement> elements = new ArrayList<>();

    // The screen size the keys are laid out on; a saved layout is stored against it
    private int panelWidth;
    private int panelHeight;

    // The keys hidden by the last "Clear all", kept until the editor step ends so the button can bring them back
    private List<keyBoardVirtualControllerElement> clearedElements = null;

    public KeyBoardController(final StreamConnection conn, FrameLayout layout, final Context context, PlatformSide side) {
        this.conn = conn;
        this.frame_layout = layout;
        this.context = context;
        this.handler = new Handler(Looper.getMainLooper());
        com.limelight.binding.input.virtual_controller.OscStyle.refresh(context, side);

        this.vibrator = DeviceVibrator.get(context);

        // Configure button
        buttonConfigure = new Button(context);
        buttonConfigure.setAlpha(0.5f);
        buttonConfigure.setFocusable(false);
        buttonConfigure.setBackgroundResource(R.drawable.ic_keyboard_setting);

        // Add long click listener for moving the configure button
        buttonConfigure.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                DelosToast.show(context, context.getString(R.string.keyboard_configure_movable), DelosToast.SHORT);
                buttonConfigure.setTag("movable");
                DeviceVibrator.vibrateOnce(vibrator, 100); // Give haptic feedback
                return true;
            }
        });

        // Add touch listener for moving
        buttonConfigure.setOnTouchListener(new View.OnTouchListener() {
            private float dX, dY;
            private float lastTouchX, lastTouchY;
            private boolean isMoving = false;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if ("movable".equals(view.getTag())) {
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            dX = view.getX() - event.getRawX();
                            dY = view.getY() - event.getRawY();
                            lastTouchX = event.getRawX();
                            lastTouchY = event.getRawY();
                            isMoving = false;
                            break;

                        case MotionEvent.ACTION_MOVE:
                            float newX = event.getRawX() + dX;
                            float newY = event.getRawY() + dY;
                            
                            // Check if actually moving (to differentiate from simple touch)
                            if (Math.abs(event.getRawX() - lastTouchX) > 5 || 
                                Math.abs(event.getRawY() - lastTouchY) > 5) {
                                isMoving = true;
                            }
                            
                            if (isMoving) {
                                // Keep button within screen bounds
                                newX = Math.max(0, Math.min(newX, frame_layout.getWidth() - view.getWidth()));
                                newY = Math.max(0, Math.min(newY, frame_layout.getHeight() - view.getHeight()));
                                
                                view.setX(newX);
                                view.setY(newY);
                            }
                            break;

                        case MotionEvent.ACTION_UP:
                            view.setTag(null);
                            if (!isMoving) {
                                // If not moving, trigger the click event
                                view.performClick();
                            }
                            break;
                    }
                    return true;
                }
                return false;
            }
        });

        buttonConfigure.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String message;

                if (currentMode == ControllerMode.Active) {
                    currentMode = ControllerMode.DisableEnableButtons;
                    showElements();
                    showControlButtons(true);
                    message = context.getString(R.string.configuration_mode_disable_enable_buttons);
                } else if (currentMode == ControllerMode.DisableEnableButtons) {
                    currentMode = ControllerMode.MoveButtons;
                    showEnabledElements();
                    showControlButtons(false);
                    message = context.getString(R.string.configuration_mode_move_buttons);
                } else if (currentMode == ControllerMode.MoveButtons) {
                    currentMode = ControllerMode.ResizeButtons;
                    message = context.getString(R.string.configuration_mode_resize_buttons);
                } else {
                    currentMode = ControllerMode.Active;
                    KeyBoardControllerConfigurationLoader.saveProfile(KeyBoardController.this, context);
                    message = context.getString(R.string.configuration_mode_exiting);
                }

                DelosToast.show(context, message, DelosToast.SHORT);

                buttonConfigure.invalidate();

                for (keyBoardVirtualControllerElement element : elements) {
                    element.invalidate();
                }
            }
        });

        // Clear All button
        buttonClearAll = new Button(context);
        buttonClearAll.setBackgroundColor(Color.DKGRAY);
        buttonClearAll.setText(context.getString(R.string.keyboard_clear_all));
        buttonClearAll.setAlpha(0.7f);
        buttonClearAll.setVisibility(View.GONE);
        buttonClearAll.setOnClickListener(v -> {
            if (clearedElements != null) {
                restoreCleared();
            } else {
                clearAll();
            }
        });

        // Add Keys button
        buttonAddKeys = new Button(context);
        buttonAddKeys.setBackgroundColor(Color.DKGRAY);
        buttonAddKeys.setText(context.getString(R.string.keyboard_add_keys));
        buttonAddKeys.setAlpha(0.7f);
        buttonAddKeys.setVisibility(View.GONE);
        buttonAddKeys.setOnClickListener(v -> showKeySelectionDialog());

        refreshLayout();
    }

    Handler getHandler() {
        return handler;
    }

    public void hide(boolean temporary) {
        for (keyBoardVirtualControllerElement element : elements) {
            element.setVisibility(View.GONE);
        }

        buttonConfigure.setVisibility(View.GONE);
        if (!temporary) {
            shown = false;
        };
    }

    public void hide() {
        hide(false);
    }

    public void show() {
        showEnabledElements();
        buttonConfigure.setVisibility(View.VISIBLE);
        shown = true;
    }

    public void showElements() {
        for (keyBoardVirtualControllerElement element : elements) {
            // In configuration mode, show all non-hidden elements
            if (currentMode == ControllerMode.DisableEnableButtons) {
                element.setVisibility(element.hidden ? View.GONE : View.VISIBLE);
            } else {
                element.setVisibility((element.hidden || !element.enabled) ? View.GONE : View.VISIBLE);
            }
        }
    }

    public void showEnabledElements() {
        for (keyBoardVirtualControllerElement element : elements) {
            // In configuration mode, show all non-hidden elements
            if (currentMode == ControllerMode.DisableEnableButtons) {
                element.setVisibility(element.hidden ? View.GONE : View.VISIBLE);
            } else {
                element.setVisibility((!element.hidden && element.enabled) ? View.VISIBLE : View.GONE);
            }
        }
    }

    public void toggleVisibility() {
        if (buttonConfigure.getVisibility() == View.VISIBLE) {
            hide();
        } else {
            show();
        }
    }

    public void removeElements() {
        forgetCleared();
        for (keyBoardVirtualControllerElement element : elements) {
            frame_layout.removeView(element);
        }
        elements.clear();

        frame_layout.removeView(buttonConfigure);
        frame_layout.removeView(buttonClearAll);
        frame_layout.removeView(buttonAddKeys);
    }

    public void setOpacity(int opacity) {
        for (keyBoardVirtualControllerElement element : elements) {
            element.setOpacity(opacity);
        }
    }

    public void addElement(keyBoardVirtualControllerElement element, int x, int y, int width, int height) {
        elements.add(element);
        FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(width, height);
        layoutParams.setMargins(x, y, 0, 0);

        frame_layout.addView(element, layoutParams);
    }

    public List<keyBoardVirtualControllerElement> getElements() {
        return elements;
    }

    private static final void _DBG(String text) {
        if (_PRINT_DEBUG_INFORMATION) {
            LimeLog.info("VirtualController: " + text);
        }
    }

    /** The size in pixels of the screen the keys were laid out on (and that a saved layout is stored against). */
    int getPanelWidth() {
        return panelWidth;
    }

    int getPanelHeight() {
        return panelHeight;
    }

    /** Lays the keys out on the window's current size. */
    public void refreshLayout() {
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        refreshLayout(screen.widthPixels, screen.heightPixels);
    }

    /** Lays the keys out on a screen of {@code screenWidth} x {@code screenHeight} pixels. */
    public void refreshLayout(int screenWidth, int screenHeight) {
        removeElements();

        panelWidth = screenWidth;
        panelHeight = screenHeight;
        int buttonSize = (int) (screenHeight * 0.06f);

        // Configure button at original position
        FrameLayout.LayoutParams configParams = new FrameLayout.LayoutParams(buttonSize, buttonSize);
        configParams.leftMargin = 20 + buttonSize;
        configParams.topMargin = 15;
        frame_layout.addView(buttonConfigure, configParams);

        // Measure the widths of both buttons
        buttonClearAll.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        buttonAddKeys.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int clearAllWidth = buttonClearAll.getMeasuredWidth();
        int addKeysWidth = buttonAddKeys.getMeasuredWidth();
        
        // Calculate center positions
        int totalWidth = clearAllWidth + addKeysWidth + 3; // 3 pixels spacing
        int screenCenter = screenWidth / 2;
        int startX = screenCenter - (totalWidth / 2);

        // Clear All button
        FrameLayout.LayoutParams clearParams = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        );
        clearParams.leftMargin = startX;
        clearParams.topMargin = 15;
        frame_layout.addView(buttonClearAll, clearParams);

        // Add Keys button
        FrameLayout.LayoutParams addParams = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        );
        addParams.leftMargin = startX + clearAllWidth + 3; // Position right after Clear All with 3px spacing
        addParams.topMargin = 15;
        frame_layout.addView(buttonAddKeys, addParams);

        // Apply default layout
        KeyBoardControllerConfigurationLoader.createDefaultLayout(this, context, conn, screenWidth, screenHeight);
        KeyBoardControllerConfigurationLoader.loadFromPreferences(this, context);

        // Rebuilding adds the buttons visible; keep the state the user chose
        if (shown) {
            show();
        } else {
            hide(true);
        }
    }

    public ControllerMode getControllerMode() {
        return currentMode;
    }

    public void sendKeyEvent(KeyEvent keyEvent) {
        ActiveKeyboardInput.Target target = ActiveKeyboardInput.connectedTarget();
        if (target == null) {
            return;
        }
        // 1 = mouse, 0 = key, 2 = stick, 3 = D-pad
        if (keyEvent.getSource() == 1) {
            target.mouseButtonEvent(keyEvent.getKeyCode(), KeyEvent.ACTION_DOWN == keyEvent.getAction());
        } else {
            target.onKey(null, keyEvent.getKeyCode(), keyEvent);
        }

        if (keyEvent.getSource() != 2) {
            vibrate(keyEvent.getAction());
        }
    }

    public void sendMouseMove(int x,int y){
        ActiveKeyboardInput.Target target = ActiveKeyboardInput.connectedTarget();
        if (target == null) {
            return;
        }
        target.mouseMove(x,y);
    }

    public void vibrate(int action) {
        if (PreferenceConfiguration.readPreferences(context).enableKeyboardVibrate && vibrator.hasVibrator()) {
            switch (action) {
                case KeyEvent.ACTION_DOWN:
                    frame_layout.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    break;
                case KeyEvent.ACTION_UP:
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        frame_layout.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY_RELEASE);
                    } else {
                        frame_layout.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    }
                    break;
                default:
                    frame_layout.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
        }
    }

    private void showControlButtons(boolean show) {
        int visibility = show ? View.VISIBLE : View.GONE;
        buttonClearAll.setVisibility(visibility);
        buttonAddKeys.setVisibility(visibility);
        if (!show) {
            forgetCleared();
        }
    }

    /** Hides every shown key without asking; the button turns into "Restore" until the editor step ends. */
    private void clearAll() {
        List<keyBoardVirtualControllerElement> cleared = new ArrayList<>();
        // Instead of removing elements, mark them as hidden
        for (keyBoardVirtualControllerElement element : elements) {
            if (!element.hidden) {
                cleared.add(element);
            }
            element.hidden = true;
            element.setVisibility(View.GONE);
        }
        if (!cleared.isEmpty()) {
            clearedElements = cleared;
            buttonClearAll.setText(context.getString(R.string.keyboard_clear_all_restore));
        }
        // Save the new state
        KeyBoardControllerConfigurationLoader.saveProfile(KeyBoardController.this, context);
        vibrate(KeyEvent.ACTION_DOWN);
    }

    private void restoreCleared() {
        for (keyBoardVirtualControllerElement element : clearedElements) {
            element.hidden = false;
            element.setVisibility(View.VISIBLE);
        }
        forgetCleared();
        KeyBoardControllerConfigurationLoader.saveProfile(KeyBoardController.this, context);
        vibrate(KeyEvent.ACTION_DOWN);
    }

    private void forgetCleared() {
        clearedElements = null;
        buttonClearAll.setText(context.getString(R.string.keyboard_clear_all));
    }

    private void showKeySelectionDialog() {
        try {
            InputStream is = context.getAssets().open("config/keyboard.json");
            int length = is.available();
            byte[] buffer = new byte[length];
            is.read(buffer);
            is.close();
            String jsonConfig = new String(buffer, "utf8");
            
            JSONObject json = new JSONObject(jsonConfig);
            JSONObject data = json.getJSONObject("data");
            JSONArray keystrokeList = data.getJSONArray("keystroke");
            JSONArray mouseList = data.getJSONArray("mouse");
            JSONArray rockerList = data.getJSONArray("rocker");
            JSONArray dpadList = data.getJSONArray("dpad");

            List<JSONObject> allItemsList = new ArrayList<>();
            List<String> keyNamesList = new ArrayList<>();

            // Add keyboard keys
            for (int i = 0; i < keystrokeList.length(); i++) {
                JSONObject key = keystrokeList.getJSONObject(i);
                key.put("type", 0); // keyboard type
                allItemsList.add(key);
                keyNamesList.add(key.getString("name"));
            }

            // Add mouse buttons
            for (int i = 0; i < mouseList.length(); i++) {
                JSONObject obj = mouseList.getJSONObject(i);
                obj.put("type", 1); // mouse type
                allItemsList.add(obj);
                keyNamesList.add(obj.getString("name"));
            }

            // Add rocker (joystick) controls
            for (int i = 0; i < rockerList.length(); i++) {
                JSONObject obj = rockerList.getJSONObject(i);
                obj.put("type", 2); // rocker type
                allItemsList.add(obj);
                keyNamesList.add(obj.getString("name") + " (Joystick)");
            }

            // Add dpad controls
            for (int i = 0; i < dpadList.length(); i++) {
                JSONObject obj = dpadList.getJSONObject(i);
                obj.put("type", 3); // dpad type
                allItemsList.add(obj);
                keyNamesList.add(obj.getString("name") + " (D-Pad)");
            }

            // Load and add custom keys
            android.content.SharedPreferences preferences = context.getSharedPreferences(GameMenu.PREF_NAME, Context.MODE_PRIVATE);
            String value = preferences.getString(GameMenu.KEY_NAME, "");

            if (!TextUtils.isEmpty(value)) {
                try {
                    KeyConfigHelper.ShortcutFile shortcutFile = KeyConfigHelper.parseShortcutFile(value);
                    if (shortcutFile != null && shortcutFile.data != null && !shortcutFile.data.isEmpty()) {
                        List<KeyConfigHelper.Shortcut> shortcutData = shortcutFile.data;
                        for (int idx = 0; idx < shortcutData.size(); idx++) {
                            KeyConfigHelper.Shortcut sc = shortcutData.get(idx);

                            String id = (sc.id == null || sc.id.isEmpty()) ? Integer.toString(idx) : sc.id;
                            String name = sc.name;

                            JSONObject customKey = new JSONObject();
                            customKey.put("type", 4); // Custom key type
                            customKey.put("name", name);
                            customKey.put("elementId", "custom_" + id);
                            customKey.put("sticky", sc.sticky);

                            JSONArray keyCodesJson = new JSONArray();
                            for (String code : sc.keys) {
                                keyCodesJson.put(code);
                            }
                            customKey.put("keys", keyCodesJson);

                            allItemsList.add(customKey);
                            keyNamesList.add(context.getString(R.string.keyboard_key_custom, name));
                        }
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                    DelosToast.show(context, context.getString(R.string.keyboard_custom_keys_error), DelosToast.SHORT, ToastKind.ERROR);
                }
            }

            String[] keyNames = keyNamesList.toArray(new String[0]);
            boolean[] checkedItems = new boolean[keyNames.length];

            AlertDialog.Builder builder = new AlertDialog.Builder(context);
            builder.setTitle(context.getString(R.string.keyboard_select_keys));
            builder.setMultiChoiceItems(keyNames, checkedItems, (dialog, which, isChecked) -> {
                checkedItems[which] = isChecked;
            });

            builder.setPositiveButton(context.getString(R.string.keyboard_add), (dialog, which) -> {
                // New keys would clash with the hidden ones "Restore" brings back
                forgetCleared();
                // Calculate button size using the same logic as createDefaultLayout
                int w = KeyBoardGeometry.keySize(panelWidth, panelHeight);

                Set<String> existingElementIds = new HashSet<>();
                List<Rect> existingPositions = new ArrayList<>();
                for (keyBoardVirtualControllerElement element : elements) {
                    if (element.getVisibility() != View.GONE) {
                        // Create a set of existing element IDs for quick lookup
                        existingElementIds.add(element.elementId);
                        // Get current element positions to avoid overlap - include ALL elements
                        try {
                            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) element.getLayoutParams();
                            if (params != null) {
                                existingPositions.add(new Rect(
                                        params.leftMargin,
                                        params.topMargin,
                                        params.leftMargin + params.width,
                                        params.topMargin + params.height
                                ));
                            }
                        } catch (ClassCastException e) {
                            // If element doesn't have FrameLayout.LayoutParams, try to get position another way
                            existingPositions.add(new Rect(
                                    (int) element.getX(),
                                    (int) element.getY(),
                                    (int) element.getX() + element.getWidth(),
                                    (int) element.getY() + element.getHeight()
                            ));
                        }
                    }
                }

                int elementsAdded = 0;
                int duplicatesFound = 0;
                // Add selected keys
                for (int i = 0; i < checkedItems.length; i++) {
                    if (checkedItems[i]) {
                        try {
                            JSONObject obj = allItemsList.get(i);
                            int type = obj.optInt("type", 0);

                            // Determine elementId to check for duplicates
                            String elementId;
                            if (type == 2 || type == 3 || type == 4) { // Rocker, D-Pad, or Custom
                                elementId = obj.getString("elementId");
                            } else { // Keyboard or Mouse
                                int code = obj.getInt("code");
                                int switchButton = obj.optInt("switchButton", 0);
                                elementId = type == 0 ? "key_" + code : "m_" + code;
                                if (switchButton == 1) {
                                    elementId = type == 0 ? "key_s_" + code : "m_s_" + code;
                                }
                            }

                            // Check for duplicates
                            if (existingElementIds.contains(elementId)) {
                                duplicatesFound++;
                                continue; // Skip this key
                            }
                            
                            // Calculate element size based on type
                            int elementSize = (type >= 2) ? (int)(w * 2.5) : w;
                            
                            // Find non-overlapping position
                            Point position = findNonOverlappingPosition(existingPositions, elementSize);
                            
                            keyBoardVirtualControllerElement newElement = null;
                            
                            if (type == 4) { // Custom Key
                                String name = obj.getString("name");
                                boolean sticky = obj.getBoolean("sticky");
                                JSONArray keysJson = obj.getJSONArray("keys");

                                short[] vkKeyCodes = new short[keysJson.length()];
                                for (int j = 0; j < keysJson.length(); j++) {
                                    String code = keysJson.getString(j);
                                    int keycode;
                                    if (code.startsWith("0x")) {
                                        keycode = Integer.parseInt(code.substring(2), 16);
                                    } else if (code.startsWith("VK_")) {
                                        Field field = KeyMapper.class.getDeclaredField(code);
                                        keycode = field.getInt(null);
                                    } else {
                                        throw new IllegalArgumentException("Unknown key code: " + code);
                                    }
                                    vkKeyCodes[j] = (short) keycode;
                                }

                                newElement = KeyBoardControllerConfigurationLoader.createCustomButton(
                                        elementId, vkKeyCodes, 1, name, -1, sticky, this, conn, context
                                );
                                addElement(newElement, position.x, position.y, w, w);

                            } else if (type == 2) { // Rocker (joystick)
                                int[] keys = new int[]{
                                    obj.getInt("upCode"),
                                    obj.getInt("downCode"),
                                    obj.getInt("leftCode"),
                                    obj.getInt("rightCode"),
                                    obj.getInt("middleCode")
                                };
                                
                                newElement = KeyBoardControllerConfigurationLoader.createKeyBoardAnalogStickButton(
                                    this, elementId, context, keys);
                                addElement(newElement, position.x, position.y, elementSize, elementSize);
                                
                            } else if (type == 3) { // D-pad
                                newElement = KeyBoardControllerConfigurationLoader.createDiaitalPadButton(
                                    elementId,
                                    obj.getInt("leftCode"),
                                    obj.getInt("rightCode"),
                                    obj.getInt("upCode"),
                                    obj.getInt("downCode"),
                                    this, context);
                                addElement(newElement, position.x, position.y, elementSize, elementSize);
                                
                            } else {
                                String name = obj.getString("name");
                                int code = obj.getInt("code");

                                if (elementId.equals("m_9") || elementId.equals("m_10") || elementId.equals("m_11")) {
                                    newElement = KeyBoardControllerConfigurationLoader.createDigitalTouchButton(
                                        elementId, code, type, 1, name, -1, this, context);
                                } else {
                                    newElement = KeyBoardControllerConfigurationLoader.createDigitalButton(
                                        elementId, code, type, 1, name, -1, 
                                        PreferenceConfiguration.readPreferences(context).stickyModifierKey && 
                                        KeyBoardControllerConfigurationLoader.isModifierKey(code), 
                                        this, context);
                                }
                                addElement(newElement, position.x, position.y, w, w);
                            }
                            
                            // Add the new element's position to the existing positions list
                            existingPositions.add(new Rect(position.x, position.y, 
                                position.x + elementSize, position.y + elementSize));

                            // Add the new elementId to the set to prevent adding it twice in the same operation
                            existingElementIds.add(elementId);
                            
                            elementsAdded++;
                            vibrate(KeyEvent.ACTION_DOWN);
                            
                        } catch (JSONException e) {
                            LimeLog.warning("Error adding key: " + e.getMessage());
                            e.printStackTrace();
                        } catch (Exception e) {
                            LimeLog.warning("Unexpected error adding key: " + e.getMessage());
                            e.printStackTrace();
                        }
                    }
                }
                
                // Build feedback message
                StringBuilder feedback = new StringBuilder();
                if (elementsAdded > 0) {
                    KeyBoardControllerConfigurationLoader.saveProfile(KeyBoardController.this, context);
                    feedback.append(context.getString(R.string.keyboard_keys_added, elementsAdded));
                }
                if (duplicatesFound > 0) {
                    if (feedback.length() > 0) {
                        feedback.append("\n");
                    }
                    feedback.append(context.getString(R.string.keyboard_duplicates_skipped, duplicatesFound));
                }

                if (feedback.length() > 0) {
                    DelosToast.show(context, feedback.toString(), DelosToast.LONG);
                }
            });

            builder.setNegativeButton(context.getString(R.string.cancel), null);
            builder.show();

        } catch (Exception e) {
            LimeLog.warning("Error loading keyboard configuration: " + e.getMessage());
            e.printStackTrace();
            DelosToast.show(context, context.getString(R.string.keyboard_load_error, e.getMessage()), DelosToast.SHORT, ToastKind.ERROR);
        }
    }

    private Point findNonOverlappingPosition(List<Rect> existingPositions, int elementSize) {
        // 1. Try to find space next to existing elements
        Point position = findPositionNextToExisting(existingPositions, elementSize);
        if (position != null) {
            return position;
        }

        // 2. If not found, search from top-left
        return findNonOverlappingPositionFromTopLeft(existingPositions, elementSize);
    }

    private Point findPositionNextToExisting(List<Rect> existingPositions, int elementSize) {
        int spacing = 10;

        for (Rect existingRect : existingPositions) {
            // Potential positions around the existing rectangle
            Point[] potentialPositions = {
                    new Point(existingRect.right + spacing, existingRect.top), // Right
                    new Point(existingRect.left - elementSize - spacing, existingRect.top), // Left
                    new Point(existingRect.left, existingRect.bottom + spacing), // Bottom
                    new Point(existingRect.left, existingRect.top - elementSize - spacing) // Top
            };

            for (Point p : potentialPositions) {
                if (isPositionFree(p, elementSize, existingPositions)) {
                    return p;
                }
            }
        }

        return null; // No free spot found
    }

    private boolean isPositionFree(Point pos, int elementSize, List<Rect> existingPositions) {
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        int screenWidth = screen.widthPixels;
        int screenHeight = screen.heightPixels;
        int spacing = 10;

        Rect newRect = new Rect(pos.x, pos.y, pos.x + elementSize, pos.y + elementSize);

        // Check screen bounds, leaving a margin
        if (newRect.left < spacing || newRect.right > screenWidth - spacing || newRect.top < 100 || newRect.bottom > screenHeight - 50) {
            return false;
        }

        // Check for overlap with other elements
        for (Rect existing : existingPositions) {
            if (Rect.intersects(existing, newRect)) {
                return false;
            }
        }

        // Check against configure button area (top left corner)
        Rect configButtonArea = new Rect(0, 0, 150, 100);
        return !Rect.intersects(configButtonArea, newRect);
    }


    private Point findNonOverlappingPositionFromTopLeft(List<Rect> existingPositions, int elementSize) {
        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        int spacing = 10; // Minimum spacing between elements

        // Start from top of screen with some margin (avoid configure button area)
        int startY = 100;
        int x = spacing;
        int y = startY;

        while (isPositionFree(new Point(x, y), elementSize, existingPositions)) {
            // Move right
            x += elementSize + spacing;

            // If reached screen width, move to next row
            if (!isPositionFree(new Point(x, y), elementSize, existingPositions)) {
                x = spacing;
                y += elementSize + spacing;
            }

            // If a free spot is found, return it
            if (isPositionFree(new Point(x, y), elementSize, existingPositions)) {
                return new Point(x, y);
            }
        }


        // If no space found, place at a default location (might overlap)
        return new Point(spacing, startY);
    }
}
