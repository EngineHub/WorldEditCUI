/*
 * Copyright (c) 2011-2024 WorldEditCUI team and contributors
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.enginehub.worldeditcui.render;

import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.RenderPipelines.DebugPrimitiveParameters;
import net.minecraft.client.renderer.pipeline.RenderPipelines.LinesParameters;
import net.minecraft.client.renderer.pipeline.variant.DebugPrimitiveRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.LineRenderPipelineVariant;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

public final class VanillaPipelineProvider implements PipelineProvider {

    public static class DefaultTypeFactory implements BatchedRenderSink.TypeFactory {
        public static final DefaultTypeFactory INSTANCE = new DefaultTypeFactory();
        private static final boolean IRIS_LOADED = FabricLoader.getInstance().isModLoaded("iris");
        private static final Map<RenderStyle.RenderType, BatchedRenderSink.VariantSet> VARIANTS = createVariants();

        private DefaultTypeFactory() {}

        private static RenderPipeline withDepthTest(
            final RenderPipeline base,
            final String name,
            final CompareOp depthTest
        ) {
            return RenderPipeline.builder(asSnippet(base))
                .withLocation(Identifier.fromNamespaceAndPath("worldeditcui", "pipeline/" + name))
                .withDepthStencilState(new DepthStencilState(depthTest, false))
                .build();
        }

        private static RenderPipeline.Snippet asSnippet(final RenderPipeline pipeline) {
            return new RenderPipeline.Snippet(
                pipeline.getShaders(),
                Optional.of(pipeline.getShaderDefines()),
                Optional.of(pipeline.getBindGroupLayouts()),
                pipeline.getColorTargetStates().toArray(ColorTargetState[]::new),
                pipeline.getColorTargetStates().size(),
                Optional.ofNullable(pipeline.getDepthStencilState()),
                Optional.of(pipeline.getPolygonMode()),
                Optional.of(pipeline.isCull()),
                pipeline.getVertexFormatBindings().toArray(VertexFormat[]::new),
                Optional.of(pipeline.getPrimitiveTopology()),
                pipeline.pushConstantSize()
            );
        }

        @Override
        public BatchedRenderSink.VariantSet forStyle(final RenderStyle.RenderType renderType) {
            final BatchedRenderSink.VariantSet variants = VARIANTS.get(renderType);
            if (variants == null) {
                throw new IllegalArgumentException("Unsupported render type " + renderType);
            }
            return variants;
        }

        private static Map<RenderStyle.RenderType, BatchedRenderSink.VariantSet> createVariants() {
            final EnumMap<RenderStyle.RenderType, BatchedRenderSink.VariantSet> variants = new EnumMap<>(RenderStyle.RenderType.class);
            for (final RenderStyle.RenderType renderType : RenderStyle.RenderType.values()) {
                final String idSuffix = renderType.name().toLowerCase(Locale.ROOT);
                final CompareOp depthTest = renderType.depthTest();
                final BatchedRenderSink.RenderTarget lines = createLinesTarget(idSuffix, depthTest);
                variants.put(renderType, new BatchedRenderSink.VariantSet(
                    createQuadsTarget(idSuffix, depthTest),
                    lines,
                    lines
                ));
            }
            return Map.copyOf(variants);
        }

        private static BatchedRenderSink.RenderTarget createQuadsTarget(final String idSuffix, final CompareOp depthTest) {
            final Map<OitStage, RenderPipeline> pipelines = pipelinesByStage(stage -> {
                final RenderPipeline base = RenderPipelines.debugPrimitive(
                    new DebugPrimitiveParameters(DebugPrimitiveRenderPipelineVariant.QUADS, stage)
                );
                final RenderPipeline pipeline = withDepthTest(base, "quads_" + idSuffix + "_" + stageName(stage), depthTest);
                if (IRIS_LOADED) {
                    IrisPipelineIntegration.registerQuads(pipeline);
                }
                return pipeline;
            });
            final RenderSetup setup = RenderSetup.builder(pipelines::get)
                .sortOnUpload()
                .createRenderSetup();
            final RenderType renderType = RenderType.create("wecui_quads_" + idSuffix, setup);
            return new BatchedRenderSink.RenderTarget(
                renderType,
                DefaultVertexFormat.POSITION_COLOR
            );
        }

        private static BatchedRenderSink.RenderTarget createLinesTarget(final String idSuffix, final CompareOp depthTest) {
            final Map<OitStage, RenderPipeline> pipelines = pipelinesByStage(stage -> {
                final RenderPipeline base = RenderPipelines.lines(
                    new LinesParameters(LineRenderPipelineVariant.TRANSLUCENT_NO_DEPTH_WRITE, stage)
                );
                final RenderPipeline pipeline = withDepthTest(base, "lines_" + idSuffix + "_" + stageName(stage), depthTest);
                if (IRIS_LOADED) {
                    IrisPipelineIntegration.registerLines(pipeline);
                }
                return pipeline;
            });
            final RenderSetup setup = RenderSetup.builder(pipelines::get)
                .createRenderSetup();
            final RenderType renderType = RenderType.create("wecui_lines_" + idSuffix, setup);
            return new BatchedRenderSink.RenderTarget(
                renderType,
                DefaultVertexFormat.POSITION_COLOR_NORMAL_LINE_WIDTH
            );
        }

        private static Map<OitStage, RenderPipeline> pipelinesByStage(final Function<OitStage, RenderPipeline> factory) {
            final Map<OitStage, RenderPipeline> pipelines = new HashMap<>();
            for (final OitStage stage : OitStage.values()) {
                pipelines.put(stage, factory.apply(stage));
            }
            pipelines.put(null, factory.apply(null));
            return pipelines;
        }

        private static String stageName(final OitStage stage) {
            return stage == null ? "default" : stage.name().toLowerCase(Locale.ROOT);
        }
    }

    @Override
    public String id() {
        return "vanilla";
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public RenderSink provide() {
        return new BatchedRenderSink(DefaultTypeFactory.INSTANCE);
    }
}
