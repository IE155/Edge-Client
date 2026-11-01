package io.qzz.iie.search;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 按 Minecraft 翻译模板的规则填充参数（{@code %s}、{@code %N$s}、{@code %%}）。
 *
 * <p>原版 {@code TranslatableContents} 的模板解析是私有实现，并且固定读取
 * {@code Language.getInstance()}，无法用来渲染另一种语言。这里复刻同样的语义，
 * 但把“取第 n 个参数”交给调用方，从而既能用英文/中文语言表渲染物品名，
 * 又能让这段纯字符串逻辑脱离 Minecraft 单独测试。</p>
 */
public final class MessageTemplate {
	private static final Pattern FORMAT_PATTERN = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%]|$)");

	private MessageTemplate() {
	}

	/**
	 * 填充模板。
	 *
	 * @param template  语言文件里的模板文本
	 * @param arguments 按下标取参数的函数，下标从 0 开始
	 * @return 填充后的文本
	 * @throws IllegalArgumentException 模板含不支持的格式、孤立 {@code %} 或参数越界时抛出，
	 *                                  调用方应回退到原始模板文本（与原版 {@code TranslatableFormatException} 行为一致）
	 */
	public static String format(String template, ArgumentSource arguments) {
		Matcher matcher = FORMAT_PATTERN.matcher(template);
		StringBuilder result = new StringBuilder(template.length());
		int cursor = 0;
		int replacementIndex = 0;
		while (matcher.find(cursor)) {
			int start = matcher.start();
			int end = matcher.end();
			if (start > cursor) {
				String prefix = template.substring(cursor, start);
				// 与语言表约定一致：普通文本里不允许出现裸 %，出现即视为模板损坏
				if (prefix.indexOf('%') != -1) {
					throw new IllegalArgumentException("unsupported percent escape: " + prefix);
				}
				result.append(prefix);
			}
			String formatType = matcher.group(2);
			String formatString = template.substring(start, end);
			if ("%".equals(formatType) && "%%".equals(formatString)) {
				result.append('%');
			} else {
				if (!"s".equals(formatType)) {
					throw new IllegalArgumentException("unsupported format: " + formatString);
				}
				String position = matcher.group(1);
				int index = position != null ? Integer.parseInt(position) - 1 : replacementIndex++;
				if (index < 0) {
					throw new IllegalArgumentException("invalid argument index: " + formatString);
				}
				result.append(arguments.get(index));
			}
			cursor = end;
		}
		if (cursor < template.length()) {
			String tail = template.substring(cursor);
			if (tail.indexOf('%') != -1) {
				throw new IllegalArgumentException("unsupported percent escape: " + tail);
			}
			result.append(tail);
		}
		return result.toString();
	}

	/**
	 * 参数来源，下标从 0 开始；越界时应抛出 {@link IllegalArgumentException}。
	 */
	@FunctionalInterface
	public interface ArgumentSource {
		String get(int index);
	}
}
