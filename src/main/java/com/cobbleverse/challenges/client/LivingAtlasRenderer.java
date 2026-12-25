package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobbleverse.challenges.atlas134.CodexMapLayout;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.MapNode;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.OrthogonalEdge;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.RegionPlan;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.ScreenRect;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.Segment;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.ViewportState;
import com.cobbleverse.challenges.client.ChallengeScreen.Rect;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;

/**
 * Shared Daily Quest 1.3.5 — The Living Atlas visual renderer used identically by BOTH
 * Legendary Codex (294) and Legendary Chronicles (160) across all 10 regions.
 *
 * Strictly preserves the Daily Quest 1.2.0 QuestTheme palette while rendering:
 *  - Full-bleed illustrated 480x270 regional pixel-art maps with aspect-preserving cover + subtle parallax
 *  - Dark-cased (#153542) glowing aqua/gold/emerald orthogonal paths strictly behind medallions
 *  - Beveled octagonal pixel medallions with dark name pills below and crisp status emblems
 *  - Floating on-map [+][-] and [Fit][Locate][Reset][Minimap] controls
 *  - Dark-teal interactive right-hand Side Inspector chrome and golden Seal/Claim CTA buttons
 */
final class LivingAtlasRenderer {
    private static final int MAP_TEX_W = 480;
    private static final int MAP_TEX_H = 270;

    enum NodeStatus {
        UNKNOWN_SECRET,
        LOCKED,
        NEEDS_SEAL,
        AVAILABLE,
        IN_PROGRESS,
        COMPLETED,
        READY_REWARD,
        CLAIMED,
        MISSING_ADDON,
        UNVERIFIED_SPAWN
    }

    @FunctionalInterface
    interface MedallionArtDrawer {
        void draw(DrawContext ctx, int x, int y, int size);
    }

    private LivingAtlasRenderer() {}

    // -------------------------------------------------------------------------
    // 1. Dedicated Map / Inspector Split (~72% map, ~28% right-hand inspector)
    // -------------------------------------------------------------------------

    static Rect mapCanvas(Rect mainArea) {
        if (mainArea.width() < 250) return mainArea;
        int inspW = Math.min(148, Math.max(106, mainArea.width() * 28 / 100));
        return new Rect(mainArea.left(), mainArea.top(), mainArea.right() - inspW - 4, mainArea.bottom());
    }

    static Rect inspectorPanel(Rect mainArea) {
        if (mainArea.width() < 250) return new Rect(mainArea.right(), mainArea.top(), mainArea.right(), mainArea.top());
        Rect mc = mapCanvas(mainArea);
        return new Rect(mc.right() + 4, mainArea.top(), mainArea.right(), mainArea.bottom());
    }

    // Floating on-map controls matching the Galar reference (bottom-left [+][-], bottom-right utility tools)
    static Rect zoomInBtn(Rect mc) {
        return new Rect(mc.left() + 6, mc.bottom() - 21, mc.left() + 21, mc.bottom() - 6);
    }

    static Rect zoomOutBtn(Rect mc) {
        return new Rect(mc.left() + 24, mc.bottom() - 21, mc.left() + 39, mc.bottom() - 6);
    }

    static Rect minimapBtn(Rect mc) {
        return new Rect(mc.right() - 21, mc.bottom() - 21, mc.right() - 6, mc.bottom() - 6);
    }

    static Rect resetBtn(Rect mc) {
        return new Rect(minimapBtn(mc).left() - 17, mc.bottom() - 21, minimapBtn(mc).left() - 2, mc.bottom() - 6);
    }

    static Rect locateBtn(Rect mc) {
        return new Rect(resetBtn(mc).left() - 17, mc.bottom() - 21, resetBtn(mc).left() - 2, mc.bottom() - 6);
    }

    static Rect fitBtn(Rect mc) {
        return new Rect(locateBtn(mc).left() - 17, mc.bottom() - 21, locateBtn(mc).left() - 2, mc.bottom() - 6);
    }

    static Rect minimapRect(Rect mc) {
        int w = Math.min(68, Math.max(46, mc.width() / 4));
        int h = Math.min(40, Math.max(28, mc.height() / 4));
        return new Rect(mc.right() - w - 6, mc.top() + 6, mc.right() - 6, mc.top() + 6 + h);
    }

    static boolean isOverMapControl(Rect mc, boolean showMinimap, double mx, double my) {
        if (zoomInBtn(mc).contains(mx, my) || zoomOutBtn(mc).contains(mx, my)
            || fitBtn(mc).contains(mx, my) || locateBtn(mc).contains(mx, my)
            || resetBtn(mc).contains(mx, my) || minimapBtn(mc).contains(mx, my)) {
            return true;
        }
        return showMinimap && mc.width() >= 165 && mc.height() >= 110 && minimapRect(mc).contains(mx, my);
    }

    // -------------------------------------------------------------------------
    // 2. Full-Bleed Illustrated Regional Pixel-Art Map Background
    // -------------------------------------------------------------------------

    static void drawRegionalMapBackground(DrawContext ctx, Rect mc, Identifier mapTex,
                                          ViewportState cam, int contentW, int contentH) {
        plate(ctx, mc.left(), mc.top(), mc.right(), mc.bottom(), OUTLINE, HEADER);
        int innerX = mc.left() + 1;
        int innerY = mc.top() + 1;
        int innerW = Math.max(1, mc.width() - 2);
        int innerH = Math.max(1, mc.height() - 2);

        if (mapTex != null) {
            // Cover-fit 480x270 map cleanly with subtle camera parallax and zero aspect distortion!
            float vpAspect = innerW / (float) innerH;
            float texAspect = MAP_TEX_W / (float) MAP_TEX_H;
            float cropW, cropH;
            if (vpAspect > texAspect) {
                cropW = MAP_TEX_W * 0.90f;
                cropH = cropW / vpAspect;
            } else {
                cropH = MAP_TEX_H * 0.90f;
                cropW = cropH * vpAspect;
            }
            cropW = Math.min(MAP_TEX_W, Math.max(120f, cropW));
            cropH = Math.min(MAP_TEX_H, Math.max(72f, cropH));

            float maxPanX = Math.max(1f, contentW * cam.zoom - innerW);
            float maxPanY = Math.max(1f, contentH * cam.zoom - innerH);
            float normX = Math.max(0f, Math.min(1f, cam.panX / maxPanX));
            float normY = Math.max(0f, Math.min(1f, cam.panY / maxPanY));

            int u = Math.round((MAP_TEX_W - cropW) * (0.25f + 0.50f * normX));
            int v = Math.round((MAP_TEX_H - cropH) * (0.25f + 0.50f * normY));
            ctx.drawTexture(mapTex, innerX, innerY, innerW, innerH,
                (float) u, (float) v, Math.round(cropW), Math.round(cropH), MAP_TEX_W, MAP_TEX_H);

            // Soft atmospheric teal contrast film so aqua connections & medallions stay razor-sharp
            ctx.fill(innerX, innerY, innerX + innerW, innerY + innerH, 0x22153542);
            // Crisp dark-teal inner bevel
            ctx.fill(innerX, innerY, innerX + innerW, innerY + 1, 0x66153542);
            ctx.fill(innerX, innerY + innerH - 1, innerX + innerW, innerY + innerH, 0x88153542);
        } else {
            // Fallback radar grid if a custom resourcepack removes the map texture
            for (int gx = innerX + 16; gx < innerX + innerW; gx += 32) {
                ctx.fill(gx, innerY, gx + 1, innerY + innerH, 0x2289F0EB);
            }
            for (int gy = innerY + 16; gy < innerY + innerH; gy += 32) {
                ctx.fill(innerX, gy, innerX + innerW, gy + 1, 0x2289F0EB);
            }
        }
    }

    // -------------------------------------------------------------------------
    // 3. Dark-Cased Orthogonal Connection Lines Strictly Behind Medallions
    // -------------------------------------------------------------------------

    static void drawOrthogonalConnections(DrawContext ctx, Rect mc, RegionPlan plan, ViewportState cam,
                                          Set<String> highlightChain, Predicate<String> isDone,
                                          Predicate<String> isAnyOfTarget, boolean reducedMotion) {
        long pulseStep = reducedMotion ? 0L : (System.currentTimeMillis() / 520L) % 2L;
        for (OrthogonalEdge edge : plan.edges()) {
            boolean inChain = highlightChain.contains(edge.fromId()) && highlightChain.contains(edge.toId());
            boolean done = isDone.test(edge.fromId());
            boolean alt = isAnyOfTarget.test(edge.toId());

            int coreColor;
            if (inChain) {
                coreColor = alt ? MILESTONE_GOLD_BACKGROUND : (pulseStep == 0L ? AQUA : HIGHLIGHT);
            } else if (done) {
                coreColor = alt ? MILESTONE_GOLD_BACKGROUND : AQUA;
            } else if (alt) {
                coreColor = MILESTONE_GOLD;
            } else {
                coreColor = HIGHLIGHT;
            }
            int outerCasing = OUTLINE;
            int coreThick = inChain ? 2 : 2;

            for (Segment s : edge.segments()) {
                int x1 = mc.left() + Math.round(s.x1() * cam.zoom - cam.panX);
                int y1 = mc.top() + Math.round(s.y1() * cam.zoom - cam.panY);
                int x2 = mc.left() + Math.round(s.x2() * cam.zoom - cam.panX);
                int y2 = mc.top() + Math.round(s.y2() * cam.zoom - cam.panY);
                if (x1 == x2) {
                    int top = Math.min(y1, y2);
                    int bot = Math.max(y1, y2);
                    ctx.fill(x1 - 2, top - 2, x1 + coreThick + 1, bot + coreThick + 1, outerCasing);
                    if (alt && !done && !inChain) {
                        for (int dy = top; dy <= bot; dy += 6) {
                            ctx.fill(x1 - 1, dy, x1 + coreThick - 1, Math.min(bot + 1, dy + 3), coreColor);
                        }
                    } else {
                        ctx.fill(x1 - 1, top - 1, x1 + coreThick - 1, bot + coreThick - 1, coreColor);
                    }
                } else {
                    int left = Math.min(x1, x2);
                    int right = Math.max(x1, x2);
                    ctx.fill(left - 2, y1 - 2, right + coreThick + 1, y1 + coreThick + 1, outerCasing);
                    if (alt && !done && !inChain) {
                        for (int dx = left; dx <= right; dx += 6) {
                            ctx.fill(dx, y1 - 1, Math.min(right + 1, dx + 3), y1 + coreThick - 1, coreColor);
                        }
                    } else {
                        ctx.fill(left - 1, y1 - 1, right + coreThick - 1, y1 + coreThick - 1, coreColor);
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4. Beveled Octagonal Pixel Medallions + Dark Name Pills Below
    // -------------------------------------------------------------------------

    static void drawOctagonalMedallion(DrawContext ctx, TextRenderer font, ScreenRect sr,
                                       NodeStatus status, boolean selected, boolean hovered,
                                       boolean shiny, boolean altRoute, boolean hasCrossRegion,
                                       boolean dimmedByFilter, String label,
                                       MedallionArtDrawer artDrawer, boolean reducedMotion) {
        int medH = Math.max(18, Math.round(sr.h() * (CodexMapLayout.MEDALLION_H / (float) CodexMapLayout.NODE_H)));
        int medSize = Math.min(sr.w(), medH);
        int mx = sr.x() + (sr.w() - medSize) / 2;
        int my = sr.y();

        // Subtle drop shadow behind medallion
        octFill(ctx, mx + 1, my + 2, medSize, medSize, 0x88142027);

        int rimColor;
        int innerBg;
        if (selected) {
            rimColor = shiny ? MILESTONE_GOLD_BACKGROUND : MILESTONE_GOLD_BACKGROUND;
            innerBg = HEADER;
        } else if (hovered) {
            rimColor = AQUA;
            innerBg = TAB_SELECTED;
        } else {
            rimColor = switch (status) {
                case READY_REWARD -> MILESTONE_GOLD_BACKGROUND;
                case CLAIMED, COMPLETED -> COMPLETE_BACKGROUND;
                case AVAILABLE, IN_PROGRESS -> shiny ? MILESTONE_GOLD : HIGHLIGHT;
                case LOCKED, NEEDS_SEAL -> shiny ? MILESTONE_GOLD : DISPLAY_MUTED;
                case MISSING_ADDON, UNVERIFIED_SPAWN -> CARD_EDGE;
                case UNKNOWN_SECRET -> HEADER_LINE;
            };
            innerBg = switch (status) {
                case READY_REWARD -> 0xFF3A4E55;
                case CLAIMED, COMPLETED -> 0xFF1D4F45;
                case MISSING_ADDON, UNVERIFIED_SPAWN -> 0xFF1A3A44;
                case UNKNOWN_SECRET -> OUTLINE;
                default -> HEADER;
            };
        }

        // Animated selection glow ring (respects reducedMotion!)
        if (selected || hovered) {
            int glowColor = selected
                ? (!reducedMotion && (System.currentTimeMillis() / 360L) % 2L == 0L ? MILESTONE_GOLD_BACKGROUND : MILESTONE_GOLD)
                : AQUA;
            octFill(ctx, mx - 2, my - 2, medSize + 4, medSize + 4, OUTLINE);
            octFill(ctx, mx - 1, my - 1, medSize + 2, medSize + 2, glowColor);
        }

        // Crisp 3-layer beveled octagon: dark outline -> bright rim -> dark interior well
        octFill(ctx, mx, my, medSize, medSize, OUTLINE);
        octFill(ctx, mx + 1, my + 1, medSize - 2, medSize - 2, rimColor);
        octFill(ctx, mx + 3, my + 3, medSize - 6, medSize - 6, innerBg);
        // Inner sky/top highlight strip inside the well for depth
        if (medSize >= 26) {
            ctx.fill(mx + 5, my + 3, mx + medSize - 5, my + 4, 0x33ECFCFC);
        }

        // Protagonist art centered cleanly inside the octagonal well
        int artPad = Math.max(4, medSize / 7);
        int artSize = Math.max(12, medSize - artPad * 2);
        artDrawer.draw(ctx, mx + (medSize - artSize) / 2, my + (medSize - artSize) / 2, artSize);

        // Slight dim veil ONLY if filtered out by search/state filter (never destroys silhouette!)
        if (dimmedByFilter) {
            octFill(ctx, mx + 2, my + 2, medSize - 4, medSize - 4, 0x88153542);
        }

        // Cross-region incoming indicator on left edge
        if (hasCrossRegion) {
            ctx.fill(mx - 4, my + medSize / 2 - 2, mx + 1, my + medSize / 2 + 2, OUTLINE);
            ctx.fill(mx - 3, my + medSize / 2 - 1, mx, my + medSize / 2 + 1, MILESTONE_GOLD_BACKGROUND);
        }

        // Alternative expedition badge top-left
        if (altRoute) {
            ctx.fill(mx - 1, my - 1, mx + 7, my + 7, OUTLINE);
            ctx.fill(mx, my, mx + 6, my + 6, TAB_SELECTED);
            ctx.fill(mx + 2, my + 1, mx + 4, my + 5, AQUA);
            ctx.fill(mx + 1, my + 2, mx + 5, my + 4, AQUA);
        }

        // Crisp top-right status emblem (padlock / star / check / ! / ?)
        int px = mx + medSize - 9;
        int py = my - 1;
        switch (status) {
            case LOCKED, NEEDS_SEAL -> drawPixelLock(ctx, px, py, status == NodeStatus.NEEDS_SEAL ? MILESTONE_GOLD_BACKGROUND : WHITE);
            case READY_REWARD -> drawStatusPip(ctx, font, px, py, MILESTONE_GOLD, MILESTONE_GOLD_BACKGROUND, "!", GOLD_INK);
            case CLAIMED, COMPLETED -> drawStatusPip(ctx, font, px, py, COMPLETE, COMPLETE_BACKGROUND, "✓", COMPLETE);
            case MISSING_ADDON -> drawStatusPip(ctx, font, px, py, MILESTONE_GOLD, HEADER, "!", MILESTONE_GOLD_BACKGROUND);
            case UNVERIFIED_SPAWN -> drawStatusPip(ctx, font, px, py, CARD_EDGE, HEADER, "?", DISPLAY_MUTED);
            case UNKNOWN_SECRET -> drawStatusPip(ctx, font, px, py, HEADER_LINE, OUTLINE, "?", AQUA);
            default -> {
                if (shiny) {
                    AtlasIcons.drawShinyEmblem(ctx, px + 2, py + 1);
                }
            }
        }
        // Subtle animated shiny sparkle on bottom-left corner when shiny & locked/active
        if (shiny && (status == NodeStatus.LOCKED || status == NodeStatus.NEEDS_SEAL || status == NodeStatus.READY_REWARD)) {
            if (reducedMotion || (System.currentTimeMillis() / 420L) % 2L == 0L) {
                AtlasIcons.drawShinyEmblem(ctx, mx + 1, my + medSize - 7);
            }
        }

        // Crisp dark-teal name pill directly below the octagonal medallion (exact Galar mockup style!)
        if (medSize >= 24 && label != null && !label.isEmpty()) {
            int maxLabelW = Math.max(medSize + 24, 62);
            String shown = trim(font, label, maxLabelW - 6);
            int pillW = Math.min(maxLabelW, font.getWidth(shown) + 8);
            int pillH = 12;
            int pillX = mx + (medSize - pillW) / 2;
            int pillY = my + medSize + 2;
            int pillBorder = selected ? MILESTONE_GOLD_BACKGROUND : hovered ? AQUA : OUTLINE;
            int pillFill = selected ? TAB_SELECTED : OUTLINE;
            stepFill(ctx, pillX, pillY, pillX + pillW, pillY + pillH, pillBorder);
            ctx.fill(pillX + 1, pillY + 1, pillX + pillW - 1, pillY + pillH - 1, pillFill);
            int textColor = shiny ? MILESTONE_GOLD_BACKGROUND : (status == NodeStatus.MISSING_ADDON ? DISPLAY_MUTED : WHITE);
            ctx.drawText(font, shown, pillX + (pillW - font.getWidth(shown)) / 2, pillY + 2, textColor, false);
        }
    }

    /** Draws a crisp beveled octagon (corners chamfered by 3px at standard medallion sizes). */
    static void octFill(DrawContext ctx, int x, int y, int w, int h, int color) {
        if (w <= 4 || h <= 4) {
            ctx.fill(x, y, x + w, y + h, color);
            return;
        }
        int c = Math.max(1, Math.min(4, Math.min(w, h) / 10));
        ctx.fill(x + c, y, x + w - c, y + h, color);
        ctx.fill(x, y + c, x + w, y + h - c, color);
        if (c >= 2) {
            ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, color);
        }
    }

    /** Crisp 9x11 pixel-art padlock icon matching the Galar mockup medallions & Inspector status row. */
    static void drawPixelLock(DrawContext ctx, int x, int y, int bodyColor) {
        // Shackle
        ctx.fill(x + 2, y, x + 7, y + 5, OUTLINE);
        ctx.fill(x + 3, y + 1, x + 6, y + 4, bodyColor);
        ctx.fill(x + 4, y + 2, x + 5, y + 4, OUTLINE);
        // Body
        ctx.fill(x + 1, y + 4, x + 8, y + 10, OUTLINE);
        ctx.fill(x + 2, y + 5, x + 7, y + 9, bodyColor);
        // Keyhole dot
        ctx.fill(x + 4, y + 6, x + 5, y + 8, OUTLINE);
    }

    private static void drawStatusPip(DrawContext ctx, TextRenderer font, int x, int y,
                                      int border, int fill, String glyph, int ink) {
        ctx.fill(x, y, x + 10, y + 10, OUTLINE);
        ctx.fill(x + 1, y + 1, x + 9, y + 9, border);
        ctx.fill(x + 2, y + 2, x + 8, y + 8, fill);
        ctx.drawText(font, glyph, x + (10 - font.getWidth(glyph)) / 2, y + 1, ink, false);
    }

    // -------------------------------------------------------------------------
    // 5. Floating On-Map Controls + Optional Minimap
    // -------------------------------------------------------------------------

    static void drawMapOverlayControls(DrawContext ctx, TextRenderer font, Rect mc,
                                       boolean showMinimap, int mouseX, int mouseY) {
        drawMapToolBtn(ctx, font, zoomInBtn(mc), "+", false, mouseX, mouseY);
        drawMapToolBtn(ctx, font, zoomOutBtn(mc), "-", false, mouseX, mouseY);
        drawMapToolBtn(ctx, font, fitBtn(mc), "⊞", false, mouseX, mouseY);
        drawMapToolBtn(ctx, font, locateBtn(mc), "◎", false, mouseX, mouseY);
        drawMapToolBtn(ctx, font, resetBtn(mc), "↺", false, mouseX, mouseY);
        drawMapToolBtn(ctx, font, minimapBtn(mc), "M", showMinimap, mouseX, mouseY);
    }

    private static void drawMapToolBtn(DrawContext ctx, TextRenderer font, Rect r,
                                       String glyph, boolean active, int mx, int my) {
        boolean hov = r.contains(mx, my);
        int edge = active || hov ? AQUA : HEADER_LINE;
        int fill = active ? TAB_SELECTED : hov ? TAB_HOVER : 0xDD204B5B;
        plate(ctx, r.left(), r.top(), r.right(), r.bottom(), OUTLINE, edge);
        ctx.fill(r.left() + 2, r.top() + 2, r.right() - 2, r.bottom() - 2, fill);
        ctx.drawText(font, glyph, r.left() + (r.width() - font.getWidth(glyph)) / 2, r.top() + 4,
            active || hov ? AQUA : WHITE, false);
    }

    static void drawMinimap(DrawContext ctx, Rect mc, RegionPlan plan, ViewportState cam,
                            java.util.function.ToIntFunction<String> nodeColorFn) {
        if (mc.width() < 165 || mc.height() < 110) return;
        Rect mm = minimapRect(mc);
        plate(ctx, mm.left(), mm.top(), mm.right(), mm.bottom(), AQUA, 0xCC153542);
        float sx = (mm.width() - 4) / (float) Math.max(1, plan.contentWidth());
        float sy = (mm.height() - 4) / (float) Math.max(1, plan.contentHeight());
        for (MapNode n : plan.nodes()) {
            int nx = mm.left() + 2 + Math.round(n.centerX() * sx);
            int ny = mm.top() + 2 + Math.round(n.centerY() * sy);
            ctx.fill(nx - 1, ny - 1, nx + 2, ny + 2, nodeColorFn.applyAsInt(n.id()));
        }
        ScreenRect vBox = CodexMapLayout.minimapViewportRect(plan, cam, mc.width(), mc.height(),
            mm.left() + 2, mm.top() + 2, mm.width() - 4, mm.height() - 4);
        ctx.drawBorder(vBox.x(), vBox.y(), vBox.w(), vBox.h(), WHITE);
    }

    // -------------------------------------------------------------------------
    // 6. Right-Hand Side Inspector Chrome & Iconic Golden CTA Button
    // -------------------------------------------------------------------------

    static void drawInspectorChrome(DrawContext ctx, Rect sc, boolean shiny) {
        plate(ctx, sc.left(), sc.top(), sc.right(), sc.bottom(), OUTLINE, HEADER);
        // Subtle aqua/gold inner pixel rim matching the Galar mockup right-hand panel
        int rim = shiny ? MILESTONE_GOLD : HEADER_LINE;
        ctx.fill(sc.left() + 2, sc.top() + 1, sc.right() - 2, sc.top() + 2, rim);
        ctx.fill(sc.left() + 2, sc.bottom() - 2, sc.right() - 2, sc.bottom() - 1, OUTLINE);
        ctx.fill(sc.left() + 1, sc.top() + 2, sc.left() + 2, sc.bottom() - 2, rim);
        ctx.fill(sc.right() - 2, sc.top() + 2, sc.right() - 1, sc.bottom() - 2, rim);
    }

    static void drawNameBanner(DrawContext ctx, TextRenderer font, int left, int top, int width,
                               String name, boolean shiny) {
        int h = 17;
        plate(ctx, left, top, left + width, top + h, shiny ? MILESTONE_GOLD : HEADER_LINE, OUTLINE);
        String shown = trim(font, name, width - 8);
        ctx.drawText(font, shown, left + (width - font.getWidth(shown)) / 2, top + 5,
            shiny ? MILESTONE_GOLD_BACKGROUND : WHITE, false);
    }

    /**
     * Iconic golden beveled Pokédex CTA button (e.g. "[🪶 Firmar sello]" or "[★ Reclamar]")
     * matching the Galar mockup's warm gold button using strictly QuestTheme constants.
     */
    static void drawGoldenActionBtn(DrawContext ctx, TextRenderer font, Rect btn, Identifier iconTex,
                                    String label, boolean hovered) {
        int fill = hovered ? HIGHLIGHT : MILESTONE_GOLD_BACKGROUND;
        plate(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), OUTLINE, MILESTONE_GOLD);
        stepFill(ctx, btn.left() + 2, btn.top() + 2, btn.right() - 2, btn.bottom() - 2, fill);
        // Top inner specular highlight
        ctx.fill(btn.left() + 3, btn.top() + 2, btn.right() - 3, btn.top() + 3, WHITE);
        int iconSpace = iconTex != null ? 16 : 0;
        String shown = trim(font, label, btn.width() - 10 - iconSpace);
        int contentW = iconSpace + font.getWidth(shown);
        int startX = btn.left() + (btn.width() - contentW) / 2;
        int centerY = btn.top() + (btn.height() - 8) / 2;
        if (iconTex != null) {
            ctx.drawTexture(iconTex, startX, btn.top() + (btn.height() - 14) / 2, 14, 14, 0f, 0f, 16, 16, 16, 16);
        }
        ctx.drawText(font, shown, startX + iconSpace, centerY, GOLD_INK, false);
    }

    static void drawTealActionBtn(DrawContext ctx, TextRenderer font, Rect btn, String label,
                                  boolean enabled, boolean active, int mx, int my) {
        boolean hov = enabled && btn.contains(mx, my);
        int edge = active ? AQUA : hov ? HEADER_LINE : OUTLINE;
        int fill = active ? TAB_SELECTED : hov ? CLAIM_HOVER : TAB_IDLE;
        plate(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), OUTLINE, edge);
        ctx.fill(btn.left() + 2, btn.top() + 2, btn.right() - 2, btn.bottom() - 2, fill);
        String shown = trim(font, label, btn.width() - 8);
        ctx.drawText(font, shown, btn.left() + (btn.width() - font.getWidth(shown)) / 2,
            btn.top() + (btn.height() - 8) / 2, active ? AQUA : enabled ? WHITE : DISPLAY_MUTED, false);
    }

    static void plate(DrawContext ctx, int left, int top, int right, int bottom, int edge, int fill) {
        stepFill(ctx, left, top, right, bottom, edge);
        if (right - left > 2 && bottom - top > 2) {
            stepFill(ctx, left + 1, top + 1, right - 1, bottom - 1, fill);
        }
    }

    static void stepFill(DrawContext ctx, int left, int top, int right, int bottom, int color) {
        if (right <= left || bottom <= top) return;
        ctx.fill(left + 1, top, right - 1, bottom, color);
        ctx.fill(left, top + 1, left + 1, bottom - 1, color);
        ctx.fill(right - 1, top + 1, right, bottom - 1, color);
    }

    static String trim(TextRenderer font, String text, int maxW) {
        if (text == null || maxW <= 4) return "";
        if (font.getWidth(text) <= maxW) return text;
        String ellipsis = "…";
        int rem = maxW - font.getWidth(ellipsis);
        return rem > 0 ? font.trimToWidth(text, rem) + ellipsis : "";
    }
}
