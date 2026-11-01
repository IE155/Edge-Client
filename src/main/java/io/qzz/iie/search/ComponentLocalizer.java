package io.qzz.iie.search;

import java.util.Optional;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * 用指定的 {@link Language} 渲染 {@link Component}。
 *
 * <p>{@code Component#getString()} 内部固定使用 {@code Language.getInstance()}，
 * 因此想拿到“英文名/中文名”这类非当前语言的文本，只能自己遍历组件树：
 * 纯文本直接取，可翻译文本按传入的语言表查模板并用 {@link MessageTemplate} 填充参数
 * （药水、附魔书等名称都是这种结构），其余文本类型不涉及语言，按原样收集。</p>
 */
public final class ComponentLocalizer {
	/**
	 * 递归深度上限。名称本身嵌套很浅，这里只用于兜住异常的自我引用组件，避免栈溢出。
	 */
	private static final int MAX_DEPTH = 32;

	private ComponentLocalizer() {
	}

	public static String render(Component component, Language language) {
		StringBuilder result = new StringBuilder();
		append(component, language, result, 0);
		return result.toString();
	}

	private static void append(Component component, Language language, StringBuilder result, int depth) {
		if (depth > MAX_DEPTH) {
			return;
		}
		ComponentContents contents = component.getContents();
		if (contents instanceof PlainTextContents plainText) {
			result.append(plainText.text());
		} else if (contents instanceof TranslatableContents translatable) {
			result.append(translate(translatable, language, depth));
		} else {
			// 键位、计分板、选择器等文本与语言无关，直接按原样收集
			contents.visit(text -> {
				result.append(text);
				return Optional.empty();
			});
		}
		for (Component sibling : component.getSiblings()) {
			append(sibling, language, result, depth + 1);
		}
	}

	private static String translate(TranslatableContents contents, Language language, int depth) {
		String fallback = contents.getFallback();
		String template = fallback != null
			? language.getOrDefault(contents.getKey(), fallback)
			: language.getOrDefault(contents.getKey());
		Object[] arguments = contents.getArgs();
		try {
			return MessageTemplate.format(template, index -> {
				if (index < 0 || index >= arguments.length) {
					throw new IllegalArgumentException(
						"argument " + index + " out of range for " + contents.getKey()
					);
				}
				return renderArgument(arguments[index], language, depth + 1);
			});
		} catch (IllegalArgumentException e) {
			// 模板损坏时原版直接显示原文，这里保持一致，宁可显示 key 也不要抛进搜索构建
			return template;
		}
	}

	private static String renderArgument(Object argument, Language language, int depth) {
		if (argument == null) {
			return "null";
		}
		if (argument instanceof Component component) {
			StringBuilder result = new StringBuilder();
			append(component, language, result, depth);
			return result.toString();
		}
		return argument.toString();
	}
}
