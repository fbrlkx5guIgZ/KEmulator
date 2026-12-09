package emulator;

import javax.microedition.lcdui.Canvas;
import java.io.File;
import java.io.FileInputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/** Adds opt-in eight-way interpretation while leaving unselected axes to KEmulator. */
final class EightWayController {
	private static final int LEGACY = 0;
	private static final int CUSTOM = 1;
	private static final int DIRECTION = 2;
	private static final int NUMPAD = 3;
	private static final float ACTIVATE = 0.45f;
	private static final float RELEASE = 0.35f;
	private static final double ANGLE_HYSTERESIS = 7.5;
	private static final Map<Integer, ControllerState> CONTROLLERS = new HashMap<Integer, ControllerState>();
	private static final Map<Integer, Integer> HELD_COUNTS = new HashMap<Integer, Integer>();
	private static Properties properties;

	private EightWayController() {}

	static synchronized boolean handleAxis(int controller, float value, int axis) {
		ControllerState state = state(controller);
		if (axis == -1) {
			if (state.dpad.mode == LEGACY) return false;
			state.dpad.pov = value;
			state.dpad.dirty = true;
			return true;
		}
		Source source;
		if (axis == 0 || axis == 1) source = state.left;
		else if (axis == 4 || axis == 5) source = state.right;
		else return false;
		if (source.mode == LEGACY) return false;
		if (axis == 0 || axis == 4) source.x = value;
		else source.y = value;
		source.dirty = true;
		return true;
	}

	static synchronized void flush() {
		for (ControllerState state : CONTROLLERS.values()) {
			updateStick(state.left);
			updateStick(state.right);
			updateDpad(state.dpad);
		}
	}

	private static ControllerState state(int index) {
		ControllerState state = CONTROLLERS.get(index);
		if (state != null) return state;
		loadProperties();
		state = new ControllerState();
		state.left.configure(index, "LeftStick");
		state.right.configure(index, "RightStick");
		state.dpad.configure(index, "DPad");
		CONTROLLERS.put(index, state);
		return state;
	}

	private static void loadProperties() {
		if (properties != null) return;
		properties = new Properties();
		File file = new File(Emulator.getUserPath(), "controller8way.properties");
		try (FileInputStream input = new FileInputStream(file)) {
			properties.load(input);
		} catch (Exception e) {
			System.err.println("[Controller8Way] Cannot read " + file + ": " + e);
		}
	}

	private static int mode(int controller, String source) {
		String value = properties.getProperty("Controller8Way." + controller + "." + source, "LEGACY");
		if ("CUSTOM".equalsIgnoreCase(value)) return CUSTOM;
		if ("DIRECTION".equalsIgnoreCase(value)) return DIRECTION;
		if ("NUMPAD".equalsIgnoreCase(value)) return NUMPAD;
		return LEGACY;
	}

	private static void updateStick(Source source) {
		if (!source.dirty || source.mode == LEGACY) return;
		source.dirty = false;
		double radius = Math.sqrt(source.x * source.x + source.y * source.y);
		int next;
		if (radius < (source.direction < 0 ? ACTIVATE : RELEASE)) next = -1;
		else {
			double angle = normalize(Math.toDegrees(Math.atan2(source.y, source.x)));
			int candidate = ((int) Math.floor((angle + 22.5) / 45.0)) & 7;
			if (source.direction >= 0 && candidate != source.direction
					&& angularDistance(angle, source.direction * 45.0) <= 22.5 + ANGLE_HYSTERESIS) {
				candidate = source.direction;
			}
			next = candidate;
		}
		change(source, next);
	}

	private static void updateDpad(Source source) {
		if (!source.dirty || source.mode == LEGACY) return;
		source.dirty = false;
		change(source, povDirection(source.pov));
	}

	private static void change(Source source, int next) {
		if (source.direction == next) return;
		int[] oldKeys = keys(source, source.direction);
		int[] newKeys = keys(source, next);
		for (int key : oldKeys) if (!contains(newKeys, key)) release(key);
		for (int key : newKeys) if (!contains(oldKeys, key)) press(key);
		source.direction = next;
	}

	private static int[] keys(Source source, int direction) {
		if (source.mode == CUSTOM) {
			int key = source.customKeys[direction + 1];
			return key == 10000 ? new int[0] : new int[]{key};
		}
		if (direction < 0) return new int[0];
		if (source.mode == NUMPAD) {
			int[] digits = {54, 57, 56, 55, 52, 49, 50, 51};
			return new int[]{digits[direction]};
		}
		int up = directionKey(Canvas.UP), left = directionKey(Canvas.LEFT);
		int right = directionKey(Canvas.RIGHT), down = directionKey(Canvas.DOWN);
		switch (direction) {
			case 0: return new int[]{right};
			case 1: return new int[]{down, right};
			case 2: return new int[]{down};
			case 3: return new int[]{down, left};
			case 4: return new int[]{left};
			case 5: return new int[]{up, left};
			case 6: return new int[]{up};
			case 7: return new int[]{up, right};
			default: return new int[0];
		}
	}

	private static void press(int key) {
		Integer count = HELD_COUNTS.get(key);
		int next = count == null ? 1 : count + 1;
		HELD_COUNTS.put(key, next);
		if (next == 1) dispatch(key, true);
	}

	private static void release(int key) {
		Integer count = HELD_COUNTS.get(key);
		if (count == null) return;
		if (count <= 1) {
			HELD_COUNTS.remove(key);
			dispatch(key, false);
		} else HELD_COUNTS.put(key, count - 1);
	}

	private static void dispatch(int key, boolean down) {
		EventQueue queue = Emulator.getEventQueue();
		if (queue == null) return;
		if (down) queue.keyPress(key);
		else queue.keyRelease(key);
	}

	private static int directionKey(int direction) {
		return KeyMapping.getArrowKeyFromDevice(direction);
	}

	private static boolean contains(int[] values, int value) {
		for (int item : values) if (item == value) return true;
		return false;
	}

	private static int povDirection(float value) {
		if (value == 0.5f) return 0;
		if (value == 0.625f) return 1;
		if (value == 0.75f) return 2;
		if (value == 0.875f) return 3;
		if (value == 1.0f) return 4;
		if (value == 0.125f) return 5;
		if (value == 0.25f) return 6;
		if (value == 0.375f) return 7;
		return -1;
	}

	private static double normalize(double angle) { return angle < 0.0 ? angle + 360.0 : angle; }

	private static double angularDistance(double a, double b) {
		double difference = Math.abs(a - b) % 360.0;
		return difference > 180.0 ? 360.0 - difference : difference;
	}

	private static final class ControllerState {
		final Source left = new Source();
		final Source right = new Source();
		final Source dpad = new Source();
	}

	private static final class Source {
		int mode;
		final int[] customKeys = new int[9];
		float x;
		float y;
		float pov;
		int direction = -1;
		boolean dirty;

		void configure(int controller, String name) {
			mode = mode(controller, name);
			for (int i = 0; i < customKeys.length; i++) customKeys[i] = 10000;
			if (mode != CUSTOM) return;
			String[] directions = {"CENTER", "RIGHT", "DOWN_RIGHT", "DOWN", "DOWN_LEFT",
					"LEFT", "UP_LEFT", "UP", "UP_RIGHT"};
			for (int i = 0; i < directions.length; i++) {
				customKeys[i] = parseTarget(properties.getProperty(
						"Controller8Way." + controller + "." + name + "." + directions[i], "NONE"));
			}
		}
	}

	private static int parseTarget(String target) {
		if ("UP".equalsIgnoreCase(target)) return directionKey(Canvas.UP);
		if ("LEFT".equalsIgnoreCase(target)) return directionKey(Canvas.LEFT);
		if ("RIGHT".equalsIgnoreCase(target)) return directionKey(Canvas.RIGHT);
		if ("DOWN".equalsIgnoreCase(target)) return directionKey(Canvas.DOWN);
		if (target != null && target.length() == 1 && target.charAt(0) >= '1' && target.charAt(0) <= '9') {
			return target.charAt(0);
		}
		return 10000;
	}
}
