package io.qzz.iie.mixin;

import io.qzz.iie.search.CreativeSearchSupport;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.multiplayer.SessionSearchTrees;
import net.minecraft.client.searchtree.SearchTree;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 把创造模式物品栏的名称搜索树替换为支持中英文名称和物品 ID 的版本。
 *
 * <p>只改「名称搜索」这一棵树的构建结果：标签搜索（{@code #} 开头）和配方搜索不受影响。
 * 注入点选在方法尾部而不是取消整个方法，是为了保留原版
 * {@code register(CREATIVE_NAMES, ...)} 的重建登记。</p>
 *
 * <p>切换语言或重载资源包时，原版不会重新调用 {@code updateCreativeTooltips}，
 * 而是直接重跑已登记的 updater，把名称树换回单语言版本；因此这里额外记住最近一次的物品快照，
 * 在 {@code rebuildAfterLanguageChange} 之后再次替换，否则多语言搜索会在换语言后悄悄失效。</p>
 */
@Mixin(SessionSearchTrees.class)
abstract class SessionSearchTreesMixin {
	@Shadow
	private CompletableFuture<SearchTree<ItemStack>> creativeByNameSearch;

	@Unique
	private HolderLookup.Provider edgeClient$registries;

	@Unique
	private List<ItemStack> edgeClient$itemStacks;

	@Inject(method = "updateCreativeTooltips", at = @At("HEAD"))
	private void edgeClient$captureCreativeItems(
		HolderLookup.Provider registries,
		List<ItemStack> itemStacks,
		CallbackInfo callbackInfo
	) {
		// 复制一份，避免原版之后复用并修改同一个物品列表导致索引基于过期内容重建
		this.edgeClient$registries = registries;
		this.edgeClient$itemStacks = List.copyOf(itemStacks);
	}

	@Inject(method = "updateCreativeTooltips", at = @At("TAIL"))
	private void edgeClient$indexLocalizedCreativeNames(
		HolderLookup.Provider registries,
		List<ItemStack> itemStacks,
		CallbackInfo callbackInfo
	) {
		this.edgeClient$replaceTree(registries, itemStacks);
	}

	@Inject(method = "rebuildAfterLanguageChange", at = @At("TAIL"))
	private void edgeClient$rebuildLocalizedCreativeNames(CallbackInfo callbackInfo) {
		if (this.edgeClient$registries != null && this.edgeClient$itemStacks != null) {
			this.edgeClient$replaceTree(this.edgeClient$registries, this.edgeClient$itemStacks);
		}
	}

	@Unique
	private void edgeClient$replaceTree(HolderLookup.Provider registries, List<ItemStack> itemStacks) {
		CompletableFuture<SearchTree<ItemStack>> vanillaTree = this.creativeByNameSearch;
		this.creativeByNameSearch = CreativeSearchSupport.buildTree(registries, itemStacks);
		// 原版树只含当前语言文本，已经不会被读取，取消它省掉一次后台构建
		vanillaTree.cancel(true);
	}
}
