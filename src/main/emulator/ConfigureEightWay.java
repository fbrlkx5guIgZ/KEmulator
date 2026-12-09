package emulator;

import net.java.games.input.Component;
import net.java.games.input.Controller;
import net.java.games.input.ControllerEnvironment;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Interactive configuration for the opt-in eight-way controller layer. */
public final class ConfigureEightWay {
	public static void main(String[] args) throws Exception {
		List<Controller> controllers = new ArrayList<Controller>();
		List<Integer> controllerIndexes = new ArrayList<Integer>();
		Set<String> signatures = new HashSet<String>();
		int emulatorIndex = 0;
		for (Controller controller : ControllerEnvironment.getDefaultEnvironment().getControllers()) {
			Controller.Type type = controller.getType();
			if (type != Controller.Type.KEYBOARD && type != Controller.Type.MOUSE) {
				if (signatures.add(signature(controller))) {
					controllers.add(controller);
					controllerIndexes.add(emulatorIndex);
				}
				emulatorIndex++;
			}
		}
		if (controllers.isEmpty()) {
			System.out.println("未检测到手柄，请连接后重试。");
			return;
		}
		BufferedReader input = new BufferedReader(new InputStreamReader(System.in));
		int selection = 0;
		if (controllers.size() > 1) {
			System.out.println("检测到多个不同手柄：");
			for (int i = 0; i < controllers.size(); i++) {
				System.out.println("  [" + i + "] " + controllers.get(i).getName());
			}
			System.out.print("选择手柄编号：");
			selection = Integer.parseInt(input.readLine().trim());
			if (selection < 0 || selection >= controllers.size()) {
				System.out.println("编号无效。");
				return;
			}
		} else System.out.println("自动选择手柄：" + controllers.get(0).getName());
		int controller = controllerIndexes.get(selection);

		Map<String, String> settings = new LinkedHashMap<String, String>();
		configure(input, settings, controller, "LeftStick", "左摇杆");
		configure(input, settings, controller, "RightStick", "右摇杆");
		configure(input, settings, controller, "DPad", "十字键");
		update(new File("controller8way.properties").toPath(), settings);
		System.out.println("\n设置已保存。请完全关闭并重新启动 KEmulator。");
	}

	private static String signature(Controller controller) {
		StringBuilder value = new StringBuilder();
		value.append(controller.getName()).append('|').append(controller.getType())
				.append('|').append(controller.getPortType()).append('|').append(controller.getPortNumber());
		for (Component component : controller.getComponents()) {
			value.append('|').append(component.getIdentifier().getName()).append(':')
					.append(component.isAnalog()).append(':').append(component.isRelative());
		}
		return value.toString();
	}

	private static void configure(BufferedReader input, Map<String, String> settings,
			int controller, String source, String label) throws Exception {
		System.out.println("\n" + label + "模式：");
		System.out.println("  [0] 原始兼容\n  [1] 逐方向绑定\n  [2] 八向预设：上下左右\n  [3] 八向预设：数字九宫格");
		System.out.print("请选择 [0-3]：");
		String value = input.readLine().trim();
		String mode = "0".equals(value) ? "LEGACY" : "1".equals(value) ? "CUSTOM"
				: "2".equals(value) ? "DIRECTION" : "3".equals(value) ? "NUMPAD" : "LEGACY";
		settings.put(key(controller, source), mode);
		if (!"CUSTOM".equals(mode)) return;
		String[][] directions = {{"CENTER", "回中"}, {"UP", "上"}, {"UP_RIGHT", "右上"},
				{"RIGHT", "右"}, {"DOWN_RIGHT", "右下"}, {"DOWN", "下"}, {"DOWN_LEFT", "左下"},
				{"LEFT", "左"}, {"UP_LEFT", "左上"}};
		System.out.println("目标候选：0=无，U=上，D=下，L=左，R=右，1-9=数字键");
		for (String[] direction : directions) {
			System.out.print(label + " " + direction[1] + " → ");
			settings.put(key(controller, source) + "." + direction[0], target(input.readLine().trim()));
		}
	}

	private static String target(String value) {
		if ("U".equalsIgnoreCase(value)) return "UP";
		if ("D".equalsIgnoreCase(value)) return "DOWN";
		if ("L".equalsIgnoreCase(value)) return "LEFT";
		if ("R".equalsIgnoreCase(value)) return "RIGHT";
		if (value.length() == 1 && value.charAt(0) >= '1' && value.charAt(0) <= '9') return value;
		return "NONE";
	}

	private static String key(int controller, String source) {
		return "Controller8Way." + controller + "." + source;
	}

	private static void update(Path file, Map<String, String> settings) throws Exception {
		List<String> lines = Files.exists(file) ? Files.readAllLines(file, StandardCharsets.ISO_8859_1)
				: new ArrayList<String>();
		List<String> output = new ArrayList<String>();
		Map<String, String> pending = new LinkedHashMap<String, String>(settings);
		for (String line : lines) {
			String replaced = null;
			for (String setting : settings.keySet()) {
				if (line.startsWith(setting + "=")) {
					output.add(setting + "=" + settings.get(setting));
					replaced = setting;
					break;
				}
			}
			if (replaced == null) output.add(line);
			else pending.remove(replaced);
		}
		for (Map.Entry<String, String> entry : pending.entrySet()) output.add(entry.getKey() + "=" + entry.getValue());
		Path temp = file.resolveSibling(file.getFileName() + ".eightway.tmp");
		Files.write(temp, output, StandardCharsets.ISO_8859_1);
		try {
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (Exception ignored) {
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}
}
