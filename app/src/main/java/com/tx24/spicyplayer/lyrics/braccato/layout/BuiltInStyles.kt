package com.tx24.spicyplayer.lyrics.braccato.layout

import com.tx24.spicyplayer.lyrics.braccato.css.Origin
import com.tx24.spicyplayer.lyrics.braccato.css.Stylesheet

/**
 * The stylesheets every page has before the theme: the default `--blyrics-*` variables, the
 * lyrics, stage and instrumental rules, and the layout container's own rules, which pin and hide
 * what the renderer measures and draws itself. All are author-origin; the theme cascades after them.
 */
object BuiltInStyles {
    /** The container class the layout rules are scoped to, beside `blyrics-container`. */
    const val LAYOUT_CLASS = "brs-layout"

    val VARIABLES_CSS = """
:root {
  --blyrics-highlight-image: none;
  --blyrics-image-glow-opacity-from: 0.5;
  --blyrics-image-glow-opacity-to: 0;

  --blyrics-ui-text-color: var(
    --blyrics-text-color,
    color(display-p3 1 1 1 / 1)
  );
  --blyrics-glow-color: var(
    --blyrics-highlight-color,
    color(display-p3 1 1 1 / 0.5)
  );
  --blyrics-error-color: color(display-p3 0.992 0.882 0.882);
  --blyrics-footer-bg-color: hsla(0, 0%, 100%, 0.1);
  --blyrics-footer-border-color: hsla(0, 0%, 100%, 0.1);
  --blyrics-footer-text-color: #aaa;
  --blyrics-footer-link-color: #fff;
  --blyrics-discord-hover-color: #5865f2;
  --blyrics-vote-hover-color: hsla(0, 0%, 100%, 0.2);
  --blyrics-lyric-active-color: var(
    --blyrics-text-color,
    color(display-p3 1 1 1 / var(--blyrics-active-opacity, 1))
  );
  --blyrics-lyric-inactive-color: color(
    from var(--blyrics-text-color, color(display-p3 1 1 1)) display-p3 r g b /
      var(--blyrics-inactive-opacity, 0.3)
  );

  --blyrics-richsync-timing-offset: 0.150s;
  --blyrics-timing-offset: 0.115s;

  --blyrics-scroll-timing-offset: 0.5s;

  --blyrics-default-font-family:
    Satoshi, var(--noto-sans-universal, "Noto Sans"), Avenir, -apple-system,
    BlinkMacSystemFont, Segoe UI, Roboto, Oxygen, Ubuntu, Cantarell, Open Sans,
    Helvetica Neue, sans-serif;
  --blyrics-font-size: 3rem;
  --blyrics-font-weight: 700;
  --blyrics-line-height: 1.333;

  --blyrics-translated-font-size: 2rem;
  --blyrics-translated-font-weight: 600;
  --blyrics-translated-color: color(
    display-p3 1 1 1 / var(--blyrics-translated-opacity, 0.6)
  );

  --blyrics-credits-label: "Written by";
  --blyrics-credits-font-size: max(0.4em, 12px);
  --blyrics-credits-opacity: 0.2;
  --blyrics-credits-focused-opacity: 0.85;

  --blyrics-footer-font-family: Satoshi, Roboto, Noto Naskh Arabic UI, Arial, sans-serif;
  --blyrics-footer-font-size: 14px;
  --blyrics-footer-font-weight: 400;

  --blyrics-animate-line-scale: 1;
  --blyrics-animate-word-wobble: 1;
  --blyrics-animate-highlight-swipe: 1;
  --blyrics-animate-highlight-glow: 1;
  --blyrics-animate-highlight-fade: 1;
  --blyrics-animate-scroll: 1;
  --blyrics-animate-instrumental: 1;
  --blyrics-animate-decoration-entry: 1;

  --blyrics-loader-transition-duration: 0.6s;
  --blyrics-loader-transition-easing: cubic-bezier(0.22, 1, 0.36, 1);
  --blyrics-scale-transition-duration: var(
    --blyrics-transition-duration,
    0.166s
  );
  --blyrics-line-enter-transform-from: scale(var(--blyrics-scale));
  --blyrics-line-enter-transform-to: scale(var(--blyrics-active-scale));
  --blyrics-line-exit-transform-from: scale(var(--blyrics-active-scale));
  --blyrics-line-exit-transform-to: scale(var(--blyrics-scale));
  --blyrics-line-enter-easing: ease;
  --blyrics-line-exit-easing: ease;

  --blyrics-lyric-highlight-fade-in-duration: var(
    --blyrics-opacity-transition,
    0.33s
  );
  --blyrics-lyric-highlight-fade-out-duration: var(
    --blyrics-opacity-transition,
    0.5s
  );
  --blyrics-lyric-highlight-fade-in-easing: ease;
  --blyrics-lyric-highlight-fade-out-easing: ease;
  --blyrics-highlight-swipe-easing: linear;
  --blyrics-highlight-swipe-start-from: -0.2;
  --blyrics-highlight-swipe-end-from: -0.1;
  --blyrics-highlight-swipe-start-to: 1.4;
  --blyrics-highlight-swipe-end-to: 1.5;
  --blyrics-highlight-glow-radius-from: 0.8rem;
  --blyrics-highlight-glow-radius-to: 0;
  --blyrics-highlight-glow-duration-ratio: 1.2;
  --blyrics-highlight-glow-min-duration: 1.2s;
  --blyrics-highlight-glow-easing: ease;

  --blyrics-wobble-duration: 1s;
  --blyrics-word-wobble-transform-from: scaleX(1);
  --blyrics-word-wobble-transform-peak: translateX(0.05em) scaleX(1.025);
  --blyrics-word-wobble-transform-settle: translateX(0) scaleX(1);
  --blyrics-word-wobble-transform-to: scaleX(1);
  --blyrics-word-wobble-peak-offset: 0.125;
  --blyrics-word-wobble-settle-offset: 0.75;
  --blyrics-word-wobble-easing: ease;
  --blyrics-word-wobble-peak-easing: ease-in-out;
  --blyrics-word-wobble-end-easing: ease-out;

  --blyrics-letter-wave-transform: translateY(-0.05em);
  --blyrics-letter-wave-settle: translateY(-0.02em);
  --blyrics-letter-wave-emphasis-scale: 1.11;
  --blyrics-letter-wave-duration: 0.9s;
  --blyrics-letter-wave-rise-easing: ease-in-out;
  --blyrics-letter-wave-fall-easing: ease-out;

  --blyrics-instrumental-fill-fade-duration: 150ms;
  --blyrics-instrumental-fill-fade-easing: ease;
  --blyrics-instrumental-fill-transform-from: translateY(78%);
  --blyrics-instrumental-fill-transform-to: translateY(-4%);
  --blyrics-instrumental-fill-easing: linear;
  --blyrics-instrumental-wave-transform-from: scaleY(1.2);
  --blyrics-instrumental-wave-transform-to: scaleY(0.0001);
  --blyrics-instrumental-wave-easing: ease-in;
  --blyrics-instrumental-wave-path-high: path("M -4 3 Q 1 2 5 3 Q 10 4 14 3 Q 18 2 22 3 Q 26 4 30 3 L 30 4 L -4 4 Z");
  --blyrics-instrumental-wave-path-low: path("M -4 3 Q 1 4 5 3 Q 10 2 14 3 Q 18 4 22 3 Q 26 2 30 3 L 30 4 L -4 4 Z");
  --blyrics-instrumental-wave-oscillation-duration: 1.25s;
  --blyrics-instrumental-wave-oscillation-easing: ease-in-out;

  --blyrics-padding: 2rem;
  --blyrics-margin: 2rem;
  --blyrics-small-border-radius: 1rem;
  --blyrics-border-radius: 1000rem;

  --blyrics-blur-amount: 30px;
  --blyrics-scale: 0.95;
  --blyrics-active-scale: 1;
  --blyrics-error-opacity: 0.33;
  --blyrics-background-blur: 100px;
  --blyrics-background-saturate: 2;

  --blyrics-lyric-scroll-timing-function: var(
    --blyrics-lyric-transition-timing-function,
    cubic-bezier(0.86, 0, 0.2, 1)
  );

  --blyrics-gradient-stops:
    transparent 0%, rgba(0, 0, 0, 0.013) 8.1%, rgba(0, 0, 0, 0.049) 15.5%,
    rgba(0, 0, 0, 0.104) 22.5%, rgba(0, 0, 0, 0.175) 29%,
    rgba(0, 0, 0, 0.259) 35.3%, rgba(0, 0, 0, 0.352) 41.2%,
    rgba(0, 0, 0, 0.45) 47.1%, rgba(0, 0, 0, 0.55) 52.9%,
    rgba(0, 0, 0, 0.648) 58.8%, rgba(0, 0, 0, 0.741) 64.7%,
    rgba(0, 0, 0, 0.825) 71%, rgba(0, 0, 0, 0.896) 77.5%,
    rgba(0, 0, 0, 0.951) 84.5%, rgba(0, 0, 0, 0.987) 91.9%, #000 100%;

  --blyrics-shimmer-gradient: linear-gradient(
    110deg,
    color-mix(in srgb, var(--blyrics-ui-text-color) 50%, transparent) 30%,
    var(--blyrics-ui-text-color) 50%,
    color-mix(in srgb, var(--blyrics-ui-text-color) 50%, transparent) 70%
  );
}

@media (prefers-reduced-motion: reduce) {
  :root {
    --blyrics-animate-line-scale: 0;
    --blyrics-animate-word-wobble: 0;
    --blyrics-animate-instrumental: 0;
    --blyrics-animate-decoration-entry: 0;

    --blyrics-scale: 1;
    --blyrics-active-scale: 1;
  }
}
"""

    val IMAGE_HIGHLIGHTS_CSS = """
.blyrics-instrumental-image { display: none; }
.blyrics--instrumental-icon[data-image-ready] .blyrics-instrumental-image { display: inline; }
.blyrics--instrumental-icon[data-image-ready] .blyrics-instrumental-color { display: none; }
@media (forced-colors: active) {
  .blyrics--instrumental-icon[data-image-ready] .blyrics-instrumental-image { display: none; }
  .blyrics--instrumental-icon[data-image-ready] .blyrics-instrumental-color { display: inline; }
}
"""

    val LYRICS_CSS = """
@import url("image-highlights.css");

.blyrics--line,
.blyrics--translated,
.blyrics--romanized {
  --blyrics-default-font-family:
    Satoshi, var(--noto-sans-universal, "Noto Sans"), Avenir, -apple-system,
    BlinkMacSystemFont, Segoe UI, Roboto, Oxygen, Ubuntu, Cantarell, Open Sans,
    Helvetica Neue, sans-serif;
  font-family: var(--blyrics-font-family, var(--blyrics-default-font-family));
}

.blyrics-container {
  font-family: var(--blyrics-font-family, var(--blyrics-default-font-family));
  font-size: var(--blyrics-font-size);
  font-weight: var(--blyrics-font-weight);
  isolation: isolate;
  line-height: var(--blyrics-line-height);
  padding-bottom: calc(var(--blyrics-padding-bottom));
  padding-top: 2rem;
  position: relative !important;
  will-change: transform;
  z-index: 1;
}

.blyrics-container > div {
  box-sizing: border-box;
  cursor: pointer;
  padding: var(--blyrics-padding) 0.25em !important;
  transform: scale(var(--blyrics-scale));
  transform-origin: left center;
}

.blyrics--active {
  cursor: default;
}

.blyrics--line {
  color: var(--blyrics-lyric-inactive-color);
  max-width: 100%;
  unicode-bidi: plaintext;
  white-space: normal;
  word-break: normal;
}

.blyrics-line-main {
  display: block;
  max-width: 100%;
  overflow-wrap: normal;
  position: relative;
  text-align: inherit;
  unicode-bidi: plaintext;
  white-space: normal;
}

.blyrics-background-line {
  display: block;
  margin-top: 0.1em;
  max-width: 100%;
  position: relative;
  text-align: inherit;
  unicode-bidi: plaintext;
  white-space: normal;
}

.blyrics-bidi-run {
  display: block;
  max-width: 100%;
  unicode-bidi: normal;
  white-space: inherit;
}

.blyrics-highlight-run {
  inset: 0 0 auto;
  pointer-events: none;
  position: absolute;
  user-select: none;
  width: auto;
  z-index: 1;
}

.blyrics-word-group {
  display: inline-block;
  max-width: 100%;
  unicode-bidi: normal;
  vertical-align: baseline;
  white-space: nowrap;
}

.blyrics-word-group-long {
  display: inline;
  overflow-wrap: anywhere;
  white-space: normal;
  word-break: break-word;
}

.blyrics--word {
  color: var(--blyrics-lyric-inactive-color);
  display: inline;
  position: relative;
  transform: translateY(0);
  unicode-bidi: normal;
  white-space: inherit;
}

.blyrics-word-group:not(.blyrics-word-group-long) .blyrics--word {
  display: inline-block;
}

.blyrics-bidi-sensitive .blyrics-word-group,
.blyrics-bidi-sensitive .blyrics-word-group-long {
  display: contents;
  max-width: none;
  overflow-wrap: normal;
  unicode-bidi: normal;
  white-space: normal;
  word-break: normal;
}

.blyrics-bidi-sensitive .blyrics--word,
.blyrics-bidi-sensitive .blyrics-word-group:not(.blyrics-word-group-long) .blyrics--word {
  display: inline;
  white-space: inherit;
}

.blyrics--word.blyrics-word-highlight {
  opacity: 0;
  pointer-events: none;
}

.blyrics--letter {
  display: inline-block;
}

.blyrics--word.blyrics-word--lettered {
  unicode-bidi: isolate;
}

.blyrics-container[data-browser-engine="gecko"] .blyrics--animating .blyrics-word--lettered {
  perspective: 100000px;
}

.blyrics--word.blyrics-word-highlight.blyrics-word-highlight--sweep {
  color: var(--blyrics-lyric-active-color);
  --blyrics-sweep-angle: 90deg;
  --blyrics-sweep-fade: calc(
    var(--blyrics-highlight-swipe-end-to, 1.5) - var(--blyrics-highlight-swipe-start-to, 1.4)
  );
}

.blyrics--word.blyrics-word-highlight.blyrics-word-highlight--sweep.blyrics-rtl,
.blyrics-sweep-window.blyrics-sweep-cell[dir="rtl"] {
  --blyrics-sweep-angle: 270deg;
}

.blyrics-word-highlight--sweep .blyrics--letter.blyrics-sweep-cell {
  --blyrics-sweep-fade: calc(
    (var(--blyrics-highlight-swipe-end-to, 1.5) - var(--blyrics-highlight-swipe-start-to, 1.4)) *
      var(--letters, 1)
  );
}

.blyrics-sweep-cell {
  direction: ltr;
  overflow: clip;
  overflow-clip-margin: 2rem;
  position: relative;
}

.blyrics-container[data-browser-engine="webkit"] .blyrics-sweep-cell {
  contain: paint;
  overflow: visible;
}

.blyrics-word-highlight--sweep.blyrics-rtl .blyrics-sweep-cell,
.blyrics-sweep-window.blyrics-sweep-cell[dir="rtl"] {
  direction: rtl;
}

.blyrics-sweep-mask {
  --blyrics-sweep-widths: calc(3 + var(--blyrics-sweep-fade));
  box-sizing: content-box;
  display: block;
  margin-inline-start: -100%;
  width: calc(var(--blyrics-sweep-widths) * 100%);
  padding-block: calc(0.5em + var(--blyrics-highlight-glow-radius-from, 0.8rem));
  margin-block: calc(-0.5em - var(--blyrics-highlight-glow-radius-from, 0.8rem));
  --blyrics-sweep-solid: calc(250% / var(--blyrics-sweep-widths));
  --blyrics-sweep-clear: calc((2.5 + var(--blyrics-sweep-fade)) * 100% / var(--blyrics-sweep-widths));
  -webkit-mask-image: linear-gradient(var(--blyrics-sweep-angle), #000 var(--blyrics-sweep-solid), #0000 var(--blyrics-sweep-clear));
  mask-image: linear-gradient(var(--blyrics-sweep-angle), #000 var(--blyrics-sweep-solid), #0000 var(--blyrics-sweep-clear));
  -webkit-mask-repeat: no-repeat;
  mask-repeat: no-repeat;
}

.blyrics-sweep-text {
  box-sizing: content-box;
  display: block;
  isolation: isolate;
  margin-inline-start: calc(100% / var(--blyrics-sweep-widths));
  position: relative;
  width: calc(100% / var(--blyrics-sweep-widths));
}

.blyrics--word.blyrics-word-highlight.blyrics-word-highlight--context {
  color: transparent;
}

.blyrics-sweep-context {
  inset: 0;
  opacity: 0;
  pointer-events: none;
  position: absolute;
  user-select: none;
  z-index: 1;
}

.blyrics-sweep-window {
  --blyrics-sweep-angle: 90deg;
  position: absolute;
}

.blyrics-sweep-window .blyrics-sweep-mask,
.blyrics-sweep-window .blyrics-sweep-text {
  height: 100%;
}

.blyrics-sweep-clone {
  color: transparent;
  max-width: none;
  position: absolute;
  text-shadow: none;
}

.blyrics-sweep-clone .blyrics--word {
  color: transparent;
}

.blyrics-sweep-clone .blyrics--word.blyrics-sweep-target {
  color: var(--blyrics-lyric-active-color);
}

[blyrics-alt-hover] .blyrics--word:hover {
  padding-block: 0.25em;
  margin-block: -0.25em;
  background-image: linear-gradient(currentColor, currentColor);
  background-position: 0 calc(50% + 0.54em);
  background-repeat: no-repeat;
  background-size: 100% 0.06em;
}

.blyrics--line > .blyrics-line-main > .blyrics-background-lyric,
.blyrics--line > .blyrics-background-line > .blyrics-background-lyric,
.blyrics--line > .blyrics-line-main > .blyrics-bidi-run > .blyrics-background-lyric,
.blyrics--line > .blyrics-background-line > .blyrics-bidi-run > .blyrics-background-lyric,
.blyrics-sweep-clone > .blyrics-background-lyric {
  font-size: 0.75em;
  font-weight: 500;
}

.blyrics--line > .blyrics-line-main > .blyrics-word-group.blyrics-background-lyric,
.blyrics--line > .blyrics-background-line > .blyrics-word-group.blyrics-background-lyric,
.blyrics--line > .blyrics-line-main > .blyrics-bidi-run > .blyrics-word-group.blyrics-background-lyric,
.blyrics--line > .blyrics-background-line > .blyrics-bidi-run > .blyrics-word-group.blyrics-background-lyric {
  color: color-mix(in srgb, var(--blyrics-lyric-inactive-color) 78%, transparent);
}

.blyrics--translated,
.blyrics--romanized {
  animation: blyrics-decoration-in calc(var(--blyrics-animate-decoration-entry) * 0.35s)
    cubic-bezier(0.25, 1, 0.5, 1) both;
  color: var(--blyrics-translated-color);
  display: block;
  font-family: var(--blyrics-translated-font-family, var(--blyrics-font-family, var(--blyrics-default-font-family)));
  font-size: var(--blyrics-translated-font-size);
  font-weight: var(--blyrics-translated-font-weight);
  line-height: normal;
  margin-top: 8px;
  max-width: 100%;
  text-align: inherit;
  unicode-bidi: plaintext;
  white-space: normal;
}

@keyframes blyrics-decoration-in {
  from {
    opacity: 0;
    transform: translateY(-0.4em);
  }
}

.blyrics-container > .blyrics-credits {
  box-sizing: border-box;
  cursor: default;
  margin: 0;
  padding: var(--blyrics-padding) 0.25em;
  transform: scale(var(--blyrics-scale));
  transform-origin: left center;
}

.blyrics-credits {
  color: var(--blyrics-ui-text-color);
  opacity: var(--blyrics-credits-opacity);
  transition: opacity 0.35s cubic-bezier(0.25, 1, 0.5, 1);
}

.blyrics-credits__text {
  display: block;
  font-size: var(--blyrics-credits-font-size);
}

.blyrics-credits__text::before {
  content: var(--blyrics-credits-label) " ";
}

.blyrics-container[data-credits-focused] > .blyrics-credits,
.blyrics-container[data-sync="none"] > .blyrics-credits {
  opacity: var(--blyrics-credits-focused-opacity);
}

.blyrics--romanized {
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-radius: 1rem;
  box-sizing: border-box;
  display: block;
  font-size: calc(var(--blyrics-translated-font-size) / 1.25);
  padding: 0.25rem 0.75rem;
  width: fit-content;
}

.blyrics-rtl {
  direction: rtl;
}

.blyrics--line[data-direction="rtl"] {
  text-align: right;
  transform-origin: right center;
}

.blyrics--line[data-agent="v2"],
.blyrics--line[data-agent="v3"] {
  text-align: right;
  transform-origin: right center !important;
}

.blyrics--line[data-agent="v1000"] {
  text-align: center;
  transform-origin: center center !important;
}

.blyrics--line[data-agent="v2"] .blyrics--romanized,
.blyrics--line[data-agent="v3"] .blyrics--romanized,
.blyrics--line[data-direction="rtl"] .blyrics--romanized {
  margin-left: auto;
}

.blyrics--line[data-agent="v1000"] .blyrics--romanized {
  margin-left: auto;
  margin-right: auto;
}

#blyrics-wrapper {
  margin-top: 0;
}
"""

    val STAGE_CSS = """
.blyrics-container[data-layout="stage"] {
  position: absolute !important;
  inset: 0;
  padding: 0 !important;
  overflow: visible;
  pointer-events: none;
}

.blyrics-container[data-layout="stage"] > :is(.blyrics--line, .blyrics-credits) {
  position: absolute !important;
  top: 0;
  right: 0;
  left: 0;
  width: fit-content;
  max-width: 100%;
  margin: 0 auto !important;
  padding: 0.1em 0.25em !important;
}

@layer braccato-stage {
  .blyrics-container[data-layout="stage"] > :is(.blyrics--line, .blyrics-credits) {
    opacity: var(--blyrics-stage-opacity, 0) !important;
  }

  .blyrics-container[data-layout="stage"] > :is(.blyrics--line, .blyrics-credits):not([data-stage-visible]) {
    visibility: hidden !important;
  }
}

.blyrics-container[data-layout="stage"] > :not(.blyrics--line, .blyrics-credits) {
  display: none !important;
}

.blyrics-container[data-layout="stage"] > * {
  text-align: center;
  transform-origin: center center !important;
}

.blyrics-container[data-layout="stage"] > .blyrics--line > .blyrics--romanized {
  margin-right: auto;
  margin-left: auto;
}

.blyrics-container[data-layout="stage"][data-stage-duet] > .blyrics--line:not([data-agent="v2"], [data-agent="v3"], [data-agent="v1000"]):not([data-direction="rtl"]),
.blyrics-container[data-layout="stage"][data-stage-duet] > .blyrics--line:is([data-agent="v2"], [data-agent="v3"])[data-direction="rtl"] {
  margin: 0 auto 0 0 !important;
  text-align: left;
  transform-origin: left center !important;
}

.blyrics-container[data-layout="stage"][data-stage-duet] > .blyrics--line:not([data-agent="v2"], [data-agent="v3"], [data-agent="v1000"]):not([data-direction="rtl"]) > .blyrics--romanized,
.blyrics-container[data-layout="stage"][data-stage-duet] > .blyrics--line:is([data-agent="v2"], [data-agent="v3"])[data-direction="rtl"] > .blyrics--romanized {
  margin-left: 0;
}

.blyrics-container[data-layout="stage"][data-stage-duet] > .blyrics--line:is([data-agent="v2"], [data-agent="v3"]):not([data-direction="rtl"]),
.blyrics-container[data-layout="stage"][data-stage-duet] > .blyrics--line:not([data-agent="v2"], [data-agent="v3"], [data-agent="v1000"])[data-direction="rtl"] {
  margin: 0 0 0 auto !important;
  text-align: right;
  transform-origin: right center !important;
}

.blyrics-container[data-layout="stage"][data-stage-duet] > .blyrics--line:is([data-agent="v2"], [data-agent="v3"]):not([data-direction="rtl"]) > .blyrics--romanized,
.blyrics-container[data-layout="stage"][data-stage-duet] > .blyrics--line:not([data-agent="v2"], [data-agent="v3"], [data-agent="v1000"])[data-direction="rtl"] > .blyrics--romanized {
  margin-right: 0;
}
"""

    val INSTRUMENTAL_CSS = """
.blyrics--instrumental-icon {
  height: var(--blyrics-font-size);
  width: calc(var(--blyrics-font-size) + var(--blyrics-font-size) / 3);
  overflow: visible;
  margin-left: calc(var(--blyrics-font-size) / -3);
}

.blyrics-rtl.blyrics--instrumental .blyrics--instrumental-icon {
  margin-left: 0;
  margin-right: calc(var(--blyrics-font-size) / -3);
}

.blyrics--instrumental[data-agent="v2"] .blyrics--instrumental-icon,
.blyrics--instrumental[data-agent="v3"] .blyrics--instrumental-icon {
  margin-left: 0px;
  margin-right: calc(var(--blyrics-font-size) / -3);
}

.blyrics--instrumental[data-agent="v1000"] .blyrics--instrumental-icon {
  margin-left: 0;
  margin-right: 0;
}

.blyrics--instrumental-bg {
  fill: var(--blyrics-lyric-inactive-color);
}

.blyrics--instrumental-fill {
  fill: var(--blyrics-lyric-active-color);
  transition: opacity var(--blyrics-lyric-highlight-fade-out-duration, 0.5s) ease;
  opacity: 0;
}

.blyrics--instrumental.blyrics--animating .blyrics--instrumental-fill {
  transition: none;
  opacity: 1;
}

.blyrics--instrumental:not(.blyrics--pre-animating) .blyrics--wave-clip {
  transition-property: transform;
  transition-duration: 1000000s;
  transition-delay: 0s;
  transform: translateY(0%);
}

.blyrics--instrumental.blyrics--pre-animating:not(.blyrics--animating) .blyrics--wave-clip {
  animation: none;
  transform: translateY(78%);
}

.blyrics--instrumental.blyrics--animating .blyrics--wave-clip {
  transition-property: transform;
  transition-duration: calc(var(--blyrics-duration, 1ms) * 1);
  transition-timing-function: linear;
  transition-delay: var(--blyrics-anim-delay);
  transform: translateY(-4%);
}

.blyrics--wave-path {
  transform-box: fill-box;
  transform-origin: bottom;
  transform: scaleY(1.2);
  d: var(--blyrics-instrumental-wave-path-high);
}

.blyrics-container[data-browser-engine="gecko"] .blyrics--wave-path {
  transform-box: view-box;
  transform-origin: 0 4px;
}

.blyrics--instrumental.blyrics--animating:not(.blyrics--paused) .blyrics--wave-path {
  transform: scaleY(0);
  transition-property: transform;
  transition-duration: calc(var(--blyrics-duration, 1ms) * 1);
  transition-timing-function: ease-in;
  transition-delay: var(--blyrics-anim-delay);
}

.blyrics--instrumental.blyrics--animating.blyrics--paused .blyrics--wave-path {
  transform: scaleY(0.0001);
  transition-duration: 10000000000s;
  transition-property: transform;
  transition-timing-function: ease-out;
  transition-delay: 0s;
}
"""

    /** The layout container's own rules. */
    val RENDERER_CSS = """
:where(:root) {
  --blyrics-default-font-family: Satoshi, var(--noto-sans-universal, "Noto Sans"), Avenir, -apple-system,
    BlinkMacSystemFont, Segoe UI, Roboto, Oxygen, Ubuntu, Cantarell, Open Sans, Helvetica Neue, sans-serif;
}

.brs-host {
  display: block;
  position: relative;
}

.brs-host > canvas.brs-canvas {
  position: sticky;
  top: 0;
  display: block;
  pointer-events: none;
  z-index: 1;
}

:where(.brs-layout.blyrics-container) {
  padding-top: 2rem;
}

.brs-layout.blyrics-container {
  filter: none !important;
  transform: none !important;
  font-family: var(--blyrics-font-family, var(--blyrics-default-font-family));
  font-size: var(--blyrics-font-size, 3rem);
  font-weight: var(--blyrics-font-weight, 700);
  line-height: var(--blyrics-line-height, 1.333);
  position: relative !important;
  isolation: isolate;
  z-index: 0 !important;
  color: var(--blyrics-lyric-inactive-color, rgb(255 255 255 / 0.3));
  text-decoration-color: var(--blyrics-lyric-active-color, rgb(255 255 255));
  caret-color: var(--blyrics-glow-color, var(--blyrics-highlight-color, rgb(255 255 255 / 0.5)));
}

.brs-layout > :is(.blyrics--line, .blyrics-credits),
.brs-layout > .blyrics--line *,
.brs-layout > .blyrics-credits > .blyrics-credits__text,
.brs-layout > .blyrics-credits > .blyrics-credits__text *,
.brs-layout > :is(.blyrics--line, .blyrics-credits)::before,
.brs-layout > :is(.blyrics--line, .blyrics-credits)::after,
.brs-layout > .blyrics--line *::before,
.brs-layout > .blyrics--line *::after,
.brs-layout > .blyrics-credits > .blyrics-credits__text::after {
  transform: none !important;
  translate: none !important;
  scale: none !important;
  animation: none !important;
  transition: none !important;
  filter: none !important;
}

.brs-layout > .blyrics--line:not(.brs-probe),
.brs-layout > .blyrics--line:not(.brs-probe) *,
.brs-layout > .blyrics-credits > .blyrics-credits__text,
.brs-layout > .blyrics-credits > .blyrics-credits__text * {
  -webkit-text-fill-color: transparent !important;
  -webkit-text-stroke-color: transparent !important;
  text-shadow: none !important;
  text-decoration-line: none !important;
  background: none !important;
  border-color: transparent !important;
  box-shadow: none !important;
  outline-color: transparent !important;
}

.brs-layout > .blyrics--line :is(img, svg, video, canvas),
.brs-layout > :is(.blyrics--line, .blyrics-credits)::before,
.brs-layout > :is(.blyrics--line, .blyrics-credits)::after,
.brs-layout > .blyrics--line *::before,
.brs-layout > .blyrics--line *::after,
.brs-layout > .blyrics-credits > .blyrics-credits__text::after {
  opacity: 0 !important;
}

.brs-layout > .blyrics--line *::selection,
.brs-layout > .blyrics-credits > .blyrics-credits__text *::selection {
  -webkit-text-fill-color: transparent;
  background-color: rgb(255 255 255 / 0.25);
}

:where(.brs-layout) > .blyrics--line {
  padding: var(--blyrics-padding, 2rem) 0.25em !important;
}

:where(.brs-layout > .blyrics--line) {
  margin: 0;
}

.brs-layout > .blyrics--line {
  box-sizing: border-box;
  cursor: pointer;
  max-width: 100%;
  text-decoration-color: var(--blyrics-lyric-active-color, rgb(255 255 255));
  unicode-bidi: plaintext;
  white-space: normal;
  word-break: normal;
  font-family: var(--blyrics-font-family, var(--blyrics-default-font-family));
}

.brs-layout > .blyrics--line.brs-sung,
.brs-layout[data-sync="none"] > .blyrics--line {
  cursor: default;
}

.brs-layout .blyrics-line-main,
.brs-layout .blyrics-background-line,
.brs-layout .blyrics-bidi-run {
  display: block;
  max-width: 100%;
  white-space: normal;
  text-align: inherit;
  position: static;
}

.brs-layout .blyrics-line-main,
.brs-layout .blyrics-background-line {
  unicode-bidi: plaintext;
}

.brs-layout .blyrics-background-line {
  margin-top: 0.1em;
}

.brs-layout .blyrics-bidi-run {
  unicode-bidi: normal;
}

.brs-layout .blyrics-word-group {
  display: inline-block;
  max-width: 100%;
  unicode-bidi: normal;
  vertical-align: baseline;
  white-space: nowrap;
}

.brs-layout .blyrics-word-group-long {
  display: inline;
  overflow-wrap: anywhere;
  white-space: normal;
  word-break: break-word;
}

.brs-layout .blyrics--word {
  display: inline !important;
  position: relative;
  unicode-bidi: normal;
  white-space: inherit;
  padding: 0 !important;
  margin: 0 !important;
}

.brs-layout .blyrics-word-group:not(.blyrics-word-group-long) .blyrics--word {
  display: inline-block !important;
}

.brs-layout .blyrics-bidi-sensitive .blyrics-word-group,
.brs-layout .blyrics-bidi-sensitive .blyrics-word-group-long {
  display: contents;
}

.brs-layout .blyrics-bidi-sensitive .blyrics--word,
.brs-layout .blyrics-bidi-sensitive .blyrics-word-group:not(.blyrics-word-group-long) .blyrics--word {
  display: inline !important;
  white-space: inherit;
}

.brs-layout .blyrics--letter {
  display: inline-block !important;
}

.brs-layout .blyrics--word.blyrics-word--lettered {
  unicode-bidi: isolate;
}

.brs-layout .blyrics-run-background {
  font-size: 0.75em;
  font-weight: 500;
}

.brs-layout .blyrics--word,
.brs-layout .blyrics-credits {
  opacity: 1 !important;
}

.brs-layout .blyrics--word,
.brs-layout .blyrics--translated,
.brs-layout .blyrics--romanized,
.brs-layout .blyrics-credits {
  pointer-events: auto !important;
}

.brs-layout .blyrics--word {
  color: var(--blyrics-lyric-inactive-color, rgb(255 255 255 / 0.3));
  text-decoration-color: var(--blyrics-lyric-active-color, rgb(255 255 255));
  caret-color: var(--blyrics-glow-color, var(--blyrics-highlight-color, rgb(255 255 255 / 0.5)));
}

:where(.brs-layout .blyrics--translated, .brs-layout .blyrics--romanized) {
  color: var(--blyrics-translated-color, rgb(255 255 255 / 0.6));
  display: block;
  font-family: var(--blyrics-translated-font-family, var(--blyrics-font-family, var(--blyrics-default-font-family)));
  font-size: var(--blyrics-translated-font-size, 2rem);
  font-weight: var(--blyrics-translated-font-weight, 600);
  line-height: normal;
  margin-top: 8px;
  max-width: 100%;
  text-align: inherit;
  unicode-bidi: plaintext;
  white-space: normal;
}

.brs-layout .blyrics--romanized {
  white-space: pre-wrap;
  border: 1px solid transparent;
  box-sizing: border-box;
  font-size: calc(var(--blyrics-translated-font-size, 2rem) / 1.25);
  width: fit-content;
}

:where(.brs-layout > .brs-probe .blyrics--romanized) {
  background: rgba(255, 255, 255, 0.05);
}

:where(.brs-layout .blyrics--romanized) {
  border-radius: 1rem;
  padding: 0.25rem 0.75rem;
}

.brs-layout .blyrics-rtl {
  direction: rtl;
}

:where(.brs-layout > .blyrics--line[data-direction="rtl"]),
:where(.brs-layout > .blyrics--line[data-agent="v2"]),
:where(.brs-layout > .blyrics--line[data-agent="v3"]) {
  text-align: right;
}

:where(.brs-layout > .blyrics--line[data-agent="v1000"]) {
  text-align: center;
}

:where(.brs-layout > .blyrics--line[data-agent="v2"] .blyrics--romanized),
:where(.brs-layout > .blyrics--line[data-agent="v3"] .blyrics--romanized),
:where(.brs-layout > .blyrics--line[data-direction="rtl"] .blyrics--romanized) {
  margin-left: auto;
}

:where(.brs-layout > .blyrics--line[data-agent="v1000"] .blyrics--romanized) {
  margin-left: auto;
  margin-right: auto;
}

:is(.brs-layout, #brs-pin#brs-pin)[data-no-lyrics="true"] > .blyrics--line :is(.blyrics-line-main, .blyrics-bidi-run),
:is(.brs-layout, #brs-pin#brs-pin) .blyrics-no-lyrics-icon {
  display: block !important;
}

:is(.brs-layout, #brs-pin#brs-pin)[data-no-lyrics="true"] > .blyrics--line::before,
:is(.brs-layout, #brs-pin#brs-pin)[data-no-lyrics="true"] > .blyrics--line::after,
:is(.brs-layout, #brs-pin#brs-pin)[data-no-lyrics="true"] > .blyrics--line *::before,
:is(.brs-layout, #brs-pin#brs-pin)[data-no-lyrics="true"] > .blyrics--line *::after,
:is(.brs-layout, #brs-pin#brs-pin) > .blyrics--instrumental::before,
:is(.brs-layout, #brs-pin#brs-pin) > .blyrics--instrumental::after,
:is(.brs-layout, #brs-pin#brs-pin) > .blyrics--instrumental *::before,
:is(.brs-layout, #brs-pin#brs-pin) > .blyrics--instrumental *::after {
  content: none !important;
}

:where(.brs-layout) .blyrics-no-lyrics-icon {
  display: block;
  font-size: 4em;
  line-height: 1.2;
}

:is(.brs-layout, #brs-pin#brs-pin) .brs-note {
  display: inline-block !important;
}

:where(.brs-layout .brs-note) {
  height: var(--blyrics-font-size, 3rem);
  width: calc(var(--blyrics-font-size, 3rem) * 4 / 3);
  margin-left: calc(var(--blyrics-font-size, 3rem) / -3);
  vertical-align: baseline;
}

:where(.brs-layout .blyrics-rtl .brs-note),
:where(.brs-layout > .blyrics--line[data-agent="v2"] .brs-note),
:where(.brs-layout > .blyrics--line[data-agent="v3"] .brs-note) {
  margin-left: 0;
  margin-right: calc(var(--blyrics-font-size, 3rem) / -3);
}

:where(.brs-layout > .blyrics--line[data-agent="v1000"] .brs-note) {
  margin: 0;
}

.brs-layout > .blyrics-credits {
  box-sizing: border-box;
  cursor: default;
  margin: 0 !important;
  padding: var(--blyrics-padding, 2rem) 0.25em !important;
  opacity: 1 !important;
}

:where(.brs-layout > .blyrics-credits) {
  color: var(--blyrics-ui-text-color, var(--blyrics-text-color, rgb(255 255 255)));
  text-align: left;
}

.brs-layout[data-layout="stage"] > .blyrics-credits {
  opacity: var(--blyrics-stage-opacity, 0) !important;
}

.brs-layout .blyrics-credits__text::before {
  content: none !important;
}

.brs-layout .blyrics-credits__text {
  display: block;
  font-size: var(--blyrics-credits-font-size, max(0.4em, 12px));
}

.brs-layout[data-layout="stage"] :is(.blyrics--word, .blyrics--translated, .blyrics--romanized) {
  pointer-events: none !important;
}

.brs-layout[data-layout="stage"] > :is(.blyrics--line, .blyrics-credits) {
  position: absolute !important;
  top: 0;
  left: 0;
  right: 0;
  width: fit-content;
  max-width: 100%;
  margin: 0 auto !important;
  padding: 0.1em 0.25em !important;
  text-align: center;
  visibility: visible !important;
}

.brs-layout[data-layout="stage"] {
  position: absolute !important;
  inset: 0;
  padding: 0 !important;
  pointer-events: none;
}

.brs-layout[data-layout="stage"] > .blyrics--line > .blyrics--romanized {
  margin-left: auto;
  margin-right: auto;
}

.brs-layout[data-layout="stage"][data-stage-duet] > .blyrics--line[data-stage-side="left"] {
  margin: 0 auto 0 0 !important;
  text-align: left;
}

.brs-layout[data-layout="stage"][data-stage-duet] > .blyrics--line[data-stage-side="left"] > .blyrics--romanized {
  margin-left: 0;
}

.brs-layout[data-layout="stage"][data-stage-duet] > .blyrics--line[data-stage-side="right"] {
  margin: 0 0 0 auto !important;
  text-align: right;
}

.brs-layout[data-layout="stage"][data-stage-duet] > .blyrics--line[data-stage-side="right"] > .blyrics--romanized {
  margin-right: 0;
}

@media (prefers-reduced-motion: reduce) {
  :where(:root) {
    --blyrics-animate-line-scale: 0;
    --blyrics-animate-word-wobble: 0;
    --blyrics-animate-instrumental: 0;
    --blyrics-animate-decoration-entry: 0;
    --blyrics-scale: 1;
    --blyrics-active-scale: 1;
  }
}
"""

    /** The app's own rules as the page around the lyrics: the first line starts at the focus. */
    val PAGE_CSS = """
.brs-layout.blyrics-container {
  padding-top: var(--blyrics-padding-top, 2rem);
}
"""

    private val imports = mapOf("image-highlights.css" to IMAGE_HIGHLIGHTS_CSS)

    private val parsed: List<Stylesheet> by lazy {
        listOf(VARIABLES_CSS, LYRICS_CSS, STAGE_CSS, INSTRUMENTAL_CSS, RENDERER_CSS, PAGE_CSS).map {
            Stylesheet.parse(it, Origin.AUTHOR) { url -> imports[url] }
        }
    }

    /** The built-in sheets, parsed once, in cascade order. */
    fun sheets(): List<Stylesheet> = parsed

    /** The built-in sheets followed by [themeCss]. */
    fun withTheme(themeCss: String): List<Stylesheet> = parsed + Stylesheet.parse(themeCss, Origin.AUTHOR)
}
