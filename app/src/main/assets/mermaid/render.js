"use strict";

(async function () {
    const diagram = document.getElementById("diagram");
    let source = (document.getElementById("source")?.textContent || "")
        .replace(/\r\n?/g, "\n")
        .trim();
    const fenced = source.match(/^```(?:mermaid|mmd)?\s*\n([\s\S]*?)\n```$/i);
    if (fenced) {
        source = fenced[1].trim();
    }
    try {
        const accent = document.body.dataset.accent;
        const config = {
            startOnLoad: false,
            securityLevel: "strict",
            suppressErrorRendering: true,
            theme: document.body.dataset.theme || "default",
            flowchart: { htmlLabels: false }
        };
        if (accent) {
            config.themeVariables = { lineColor: accent };
        }
        mermaid.initialize(config);
        const result = await mermaid.render("nexo-diagram", source);
        diagram.innerHTML = result.svg;
        const svg = diagram.querySelector("svg");
        if (svg) {
            const inlineMax = parseFloat(svg.style.maxWidth);
            svg.style.maxWidth = Number.isFinite(inlineMax) ? `min(100%, ${inlineMax}px)` : "100%";
            svg.style.height = "auto";
        }
    } catch (error) {
        const message = document.createElement("pre");
        message.textContent = "无法绘制 Mermaid 图表\n" + (error?.message || String(error));
        diagram.replaceChildren(message);
    }
})();
