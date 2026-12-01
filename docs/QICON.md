# The `.qicon` icon format

**Specification, format version 1**

This document specifies the `.qicon` file format and how Q Launcher reads, lays out, draws and
applies it. It is written from Q Launcher's implementation; where this document and the code
disagree, the code is what Q Launcher does, and this document is wrong. The implementation lives in:

| File | What it does |
|---|---|
| `app/src/main/java/org/cygnusx1/qlauncher/apps/qicon/QIconSpec.kt` | The model, the `icon.xml` parser, value parsing, language tags, resolving a look |
| `app/src/main/java/org/cygnusx1/qlauncher/apps/qicon/QIconArchive.kt` | Reading the zip archive, size limits, the description cache, card icon URIs |
| `app/src/main/java/org/cygnusx1/qlauncher/apps/qicon/QIconLayoutEngine.kt` | Where the logo and the words go |
| `app/src/main/java/org/cygnusx1/qlauncher/apps/qicon/QIconImages.kt` | Drawing, fonts, logo decoding, the Coil image-loader integration |
| `app/src/main/java/org/cygnusx1/qlauncher/apps/qicon/BundledQIcons.kt` | The icons Q Launcher ships (*Built-in icons*) |
| `app/src/main/java/org/cygnusx1/qlauncher/data/QIconStyle.kt` | A card's own choices, and a preset's |

The key words **must**, **must not**, **should** and **may** are used as in RFC 2119.

---

## 1. Overview

A `.qicon` file describes one app icon as parts rather than as a finished picture:

- a **logo** — a raster picture, usually the app's mark without any words;
- **words** — real text, drawn by Q Launcher in a font the file names or carries, each word in
  its own colour if wanted;
- a **background** — none (transparent), a colour, or a vertical two-colour gradient;
- a **logo shadow** — optional, soft, following the logo's outline;
- **presets** — named looks the file offers, each a set of changes to the file's own look.

Q Launcher composes these at the exact pixel size of each card, so words stay sharp at any card
size, and one file can be shown many ways: with or without words, bigger or smaller, on the
wallpaper or on a background, in other colours. A user changes these per card in **Icon style**.

## 2. Terms

| Term | Meaning |
|---|---|
| **Card** | The rectangle a home-screen item is drawn in. Its size depends on the user's settings (card size, aspect ratio, row). |
| **H** | The card's height in pixels. All sizes in `icon.xml` are fractions of H. |
| **W** | The card's width in pixels. |
| **The file's own look** | What `icon.xml` describes outside `<presets>`. |
| **Style** | A set of changes applied over the file's own look: a preset's, or a card's (§5). |
| **Look** | The result of applying a style to the file: everything needed to draw (§5). |
| **Default style** | The style a card has before the user picks one: the default preset's, or none (§5.1). |
| **Ink** | The pixels a line of text actually covers, as opposed to its advance box. |

## 3. The file

### 3.1 Name

A `.qicon` file's name **must** end in `.qicon`; the comparison ignores case (`Plex.QICON` is
one). There is no registered media type; when one is needed, use `application/zip`.

In an icon set (§10.1) the file name, without its extension, is the icon's display name, so it
**should** be the app's name, e.g. `Electric Eel.qicon`.

### 3.2 Container

A `.qicon` file **must** be a zip archive that `java.util.zip.ZipFile` can open: stored or
deflated entries, no encryption, no multi-volume archive. Zip64 is accepted where the platform
accepts it.

Entry names are exact and case-sensitive. `icon.xml` **must** be at the top of the archive (its
entry name is exactly `icon.xml`). Every other file is found by the entry name `icon.xml` gives
for it, which **may** include folders (`art/logo.png`).

Entries `icon.xml` does not name are ignored. A licence for an included font (`OFL.txt`)
**should** be included.

Building one from a folder:

```sh
cd electric-eel
zip -X -9 "../Electric Eel.qicon" icon.xml logo.png FiraSans-Heavy.otf OFL.txt
```

Do not zip the folder itself (`zip -r x.qicon electric-eel/`): the entries would then be
`electric-eel/icon.xml`, and `icon.xml` would be missing.

### 3.3 Entries

| Entry | Required | Content |
|---|---|---|
| `icon.xml` | yes | The description (§4). |
| The logo | when `<logo>` is present | A picture Android's `BitmapFactory` decodes: PNG, WebP or JPEG (also GIF and BMP, first frame). Transparency is kept. Named by `<logo src>`. |
| Font files | when named | TrueType or OpenType (`.ttf`, `.otf`, including CFF-based OpenType). Named by `<text font>` or a preset's `font`. |

A name counts as a font **file** when it matches `.*\.(ttf|otf)` ignoring case; any other font
name is a font **family** (§8). A font file that is named **must** exist in the archive.

### 3.4 Limits

Q Launcher refuses a file over these limits; the whole icon is then unreadable (§10.7).

| What | Limit |
|---|---|
| `icon.xml` | 256 KiB (262 144 bytes) |
| The logo entry | 8 MiB |
| Each font entry | 8 MiB |
| Font files | 4 different files |
| Words | 12 |
| Characters in a word | 64 |
| Presets | 24 |
| Characters in a preset name (and in each translation) | 48 |

Sizes are checked twice: against the size an entry declares, and against the bytes actually
read, so a wrong declared size cannot get past them.

A logo larger than needed is decoded smaller (§7.4); 512–1024 pixels on its longer side is
plenty for any card.

## 4. `icon.xml`

### 4.1 General rules

- **Encoding.** XML 1.0. The encoding comes from the XML declaration or a byte-order mark;
  without either it is UTF-8.
- **Names.** Element and attribute names are case-sensitive and have no namespace. Attribute
  *values* that are keywords (`row`, `on`, `true`, …) ignore case.
- **Whitespace.** Attribute values are trimmed before use. A word's text is trimmed (§4.4.5).
- **Unknown content.** An element Q Launcher does not know is skipped together with everything
  inside it; an attribute it does not know is ignored. Newer files therefore still show in older
  versions, without what is new.
- **Errors.** A value that is present but not understood is an error, never silently replaced
  by a default: an icon is either drawn as its author meant or not at all. An error makes the
  whole file unreadable (§10.7).
- **Order.** Child elements may come in any order. If an element that should appear once appears
  twice, the last one wins. Several `<presets>` elements add their presets up, but only the last
  one's `default` counts (a last `<presets>` without `default` leaves none).

### 4.2 Value types

| Type | Syntax | Notes |
|---|---|---|
| **fraction** | A decimal number: `0.524`, `.5`, `1` | A fraction of the card's height H. Each attribute has its own range; a value outside it is an error. `NaN` is an error. |
| **colour** | `#RGB`, `#RRGGBB` or `#AARRGGBB`, hexadecimal, either case | `#RGB` means `#RRGGBB` with each digit doubled. Without alpha, the colour is opaque. `#ARGB` (4 digits), names (`red`) and `rgb()` are errors. |
| **switch** | `on`, `true`, `yes` / `off`, `false`, `no` | Case is ignored. Anything else is an error. |
| **scale** | `125%` or `1.25` | A percentage of what the file gives (`1.25` = 125%). Rounded to a whole percent and then **clamped** (not an error) to its range: 50–200%, or 0–200% for `gap-scale`. Not a number is an error. |
| **weight** | An integer 100–900 | CSS font weight: 400 regular, 700 bold, 800 extra bold. Anything else is an error. |
| **language tag** | BCP 47: `de`, `pt-BR`, `zh-TW`, `pt_BR` | See §9.2. |
| **name** | Text | Trimmed; must not be empty. |

### 4.3 Structure

```
qicon                       (root, required)
├── background              (0–1)
├── logo                    (0–1)
├── text                    (0–1)
│   └── word                (0–12)   or plain text content
└── presets                 (0–n, their presets add up)
    └── preset              (0–24 in total)
        ├── word            (0–12)
        └── name            (0–n)
```

A file **must** have a logo or at least one word, or both.

### 4.4 Elements

#### 4.4.1 `<qicon>`

The root element. A document whose root is anything else is an error.

| Attribute | Type | Default | Meaning |
|---|---|---|---|
| `version` | integer | — | The format version. Write `1`. Q Launcher does not read it today. |
| `layout` | `auto`, `row`, `column` | `auto` | How the logo and the words are arranged (§6). `row`: words to the right of the logo. `column`: words under the logo. `auto`: a row when the card is at least 1.25 times as wide as it is high, else a column. |

#### 4.4.2 `<background>`

The background of the card, under the logo and the words. Optional.

| Attribute | Type | Default | Meaning |
|---|---|---|---|
| `color` | colour | none | The background colour; the top colour of a gradient when `bottom-color` is given. |
| `bottom-color` | colour | none | With it, the background is a vertical linear gradient from `color` at the top edge to `bottom-color` at the bottom edge. Requires `color`: `bottom-color` without `color` is an error. |
| `transparent` | switch | `on` when there is no `color`, `off` when there is | `on`: no background is drawn; the icon sits straight on the wallpaper, and the card has no background and no focus glow (§10.6). `off`: the background is drawn; without a `color` the card's own background colour (*Cards › Background color*) shows. |

Without a `<background>` element the icon is transparent.

#### 4.4.3 `<logo>`

The logo picture. Optional.

| Attribute | Type | Required / default | Range | Meaning |
|---|---|---|---|---|
| `src` | entry name | required | — | The logo's entry in the archive. An empty or missing `src` is an error. |
| `size` | fraction | `0.6` | 0.05–1 | The logo's height, as a fraction of H. Its width follows the picture's aspect ratio. |
| `shadow` | colour | none | — | A soft shadow under the logo, in this colour. The colour's alpha is the shadow's strength (`#80000000` is black at 50%). Without `shadow` the logo has none, and `shadow-blur` and `shadow-y` are ignored. |
| `shadow-blur` | fraction | `0.04` | 0–0.25 | The blur radius. Below half a pixel the shadow is a sharp copy of the outline. |
| `shadow-y` | fraction | `0` | −0.25–0.25 | How far the shadow is moved down (up when negative). |

The picture's size in the file is its size: crop it to the logo, transparent margins included in
the measured size. The shadow follows the picture's alpha, so it also shows through
see-through parts of the logo.

#### 4.4.4 `<text>`

The words. Optional.

| Attribute | Type | Default | Range | Meaning |
|---|---|---|---|---|
| `font` | font file or family | Q Launcher's font | — | See §8. |
| `weight` | weight | `400` | 100–900 | The weight for a font family. Ignored for a font file, which is used as it is. |
| `size` | fraction | `0.16` | 0.02–0.6 | The font size (the em, not the cap height), as a fraction of H. |
| `gap` | fraction | `0.05` | 0–0.5 | The space between the logo and the ink of the words: horizontal in a row, vertical in a column. Only used when there are both a logo and words. |
| `color` | colour | `#FFFFFF` | — | The colour of every word that has none of its own. |

The words are either `<word>` children (§4.4.5) or, when there are none, the element's own text:
`<text>Electric Eel</text>` is two words, split at runs of whitespace, all in `color`. When there
is at least one `<word>`, text directly inside `<text>` is ignored. A `<text>` with no words
(no `<word>` and only whitespace) is allowed but draws nothing; with no logo either, the file is
an error.

#### 4.4.5 `<word>` (inside `<text>`)

One word, or one run of text in one colour. Its content is trimmed at both ends, and spaces
inside it are kept (`<word>Prime Video</word>` is one run). An empty word is dropped. A `<word>`
**must not** contain elements.

| Attribute | Type | Default | Meaning |
|---|---|---|---|
| `color` | colour | the text's `color` | This word's colour. |

Words are drawn in file order, left to right, separated by one space (§7.3).

#### 4.4.6 `<presets>`

The looks the file offers. Optional. Holds `<preset>` elements; other children are skipped.

| Attribute | Type | Default | Meaning |
|---|---|---|---|
| `default` | preset name | none | The preset a card starts with (§5.1). It **must** name a preset of the file, by its `name`; otherwise it is an error. |

#### 4.4.7 `<preset>`

A named style (§5). Each attribute changes only what it names; everything it does not name stays
as the file's own look.

| Attribute | Type | Meaning |
|---|---|---|
| `name` | name, required, at most 48 characters | Identifies the preset and is shown when there is no translation for the app's language (§9). Preset names **must** be different from each other. |
| `text` | switch | Shows or hides the words. |
| `logo-scale` | scale, 50–200% | The logo's size, as a percentage of `<logo size>`. |
| `text-scale` | scale, 50–200% | The font size, as a percentage of `<text size>`. |
| `gap-scale` | scale, 0–200% | The gap, as a percentage of `<text gap>`. |
| `transparent` | switch | Overrides `<background transparent>`. |
| `background` | colour | A plain background colour. It replaces both `<background color>` and any gradient. |
| `text-color` | colour | One colour for every word. |
| `shadow` | switch | Turns the logo's shadow off (or back on). Has no effect when `<logo>` has no `shadow`. |
| `font` | font file or family | Another font for the words (§8). |
| `weight` | weight | The weight with that font (or with the file's font family). |

Children:

- `<word index="N" color="…"/>` — colours word *N*, counted from 1 (1–12). `index` and `color`
  are both required. An index beyond the file's words is allowed and has no effect.
- `<name lang="…">…</name>` — the preset's name in one language (§9). `lang` is required and
  must be a language tag; the text must not be empty and is at most 48 characters. A second
  `<name>` for the same language replaces the first.

A preset with no attributes and no children is the file's own look under a name of its own.

### 4.5 Whole-document checks

After parsing, these make the file an error:

- neither a logo nor any word;
- two presets with the same `name`;
- a `<presets default>` that names no preset;
- a font file named (by `<text font>` or any preset) that is not in the archive, or more than
  four different font files;
- a logo entry that is missing or does not decode as a picture.

### 4.6 A complete example

```xml
<?xml version="1.0" encoding="utf-8"?>
<qicon version="1" layout="auto">
    <background color="#222E42" bottom-color="#1C2636" transparent="false" />
    <logo src="logo.png" size="0.524" shadow="#80000000" shadow-blur="0.08" shadow-y="0.01" />
    <text font="FiraSans-Heavy.otf" size="0.166" gap="0.078" color="#FFFFFF">
        <word>Electric</word>
        <word color="#00D4FF">Eel</word>
    </text>
    <presets default="Logo on background">
        <preset name="Banner">
            <name lang="de">Banner</name>
            <name lang="fr">Bannière</name>
        </preset>
        <preset name="Transparent" transparent="true" shadow="off" font="Inter" weight="800"
                logo-scale="102%" text-scale="92%" gap-scale="93%">
            <name lang="de">Transparent</name>
        </preset>
        <preset name="Logo" transparent="true" shadow="off" text="off" logo-scale="125%" />
        <preset name="Logo on background" transparent="false" text="off" logo-scale="125%">
            <name lang="de">Logo mit Hintergrund</name>
        </preset>
    </presets>
</qicon>
```

The full file, with all 46 translations, is
[`examples/qicon/electric-eel/icon.xml`](../examples/qicon/electric-eel/icon.xml), built into
[`examples/qicon/Electric Eel.qicon`](../examples/qicon/Electric%20Eel.qicon).

## 5. Styles and looks

A **style** holds the changes a preset or a card makes; every field may be absent, meaning "as
the file says". Its fields, with the `<preset>` attribute each comes from:

| Field | Preset attribute | Card can set it in *Icon style* |
|---|---|---|
| `showText` | `text` | yes |
| `logoScale` | `logo-scale` | yes |
| `textScale` | `text-scale` | yes |
| `gapScale` | `gap-scale` | no (presets only) |
| `transparent` | `transparent` | yes |
| `background` | `background` | yes |
| `textColor` | `text-color` | yes |
| `wordColors` | `<word index color>` (index − 1) | yes |
| `shadow` | `shadow` | yes |
| `font` | `font` | no (presets only) |
| `fontWeight` | `weight` | no (presets only) |

### 5.1 Which style applies

- A card holds either **no style of its own** or **one style**. Picking a preset copies the
  preset's style into the card; changing one setting then changes that copy.
- A card with no style of its own uses the **default style**: the style of the preset named by
  `<presets default>`, or, without one, the empty style (the file's own look).
- An empty style held by a card (e.g. after picking a preset with no attributes) means the
  file's own look, not the default preset.

### 5.2 Resolving the look

The look is computed field by field from the style *s* and the file:

| Look field | Value |
|---|---|
| layout | `<qicon layout>` |
| transparent | *s*.transparent if set, else the file's transparency (§4.4.2) |
| background | *s*.background if set, else `<background color>` (may be none) |
| bottom colour | `<background bottom-color>`, but none when *s*.background is set |
| shadow | `<logo shadow>` with its blur and offset, unless *s*.shadow is off; none without a `<logo shadow>` |
| font | *s*.font if set, else `<text font>` |
| weight | *s*.fontWeight if set, else `<text weight>`, else 400 |
| logo size | `<logo size>` × scale(*s*.logoScale), then clamped to 0.05–1; 0 without a logo |
| words shown | the file has at least one word, and *s*.showText is not off |
| font size | `<text size>` × scale(*s*.textScale), then clamped to 0.02–0.6 |
| gap | `<text gap>` × scale(*s*.gapScale, minimum 0) |
| word *i*'s colour | the first of: *s*.wordColors[*i*], *s*.textColor, the word's own `color`, `<text color>` |

`scale(p)` is *p*/100, with *p* defaulting to 100 and clamped to 50–200 (0–200 for the gap).

## 6. Layout

Layout places the logo and the words on a card W × H pixels. All arithmetic is in floating point.

**Inputs.** The look (§5.2); the logo picture's aspect ratio *a* = width / height (0 without a
logo); and the text's ink, measured once with the chosen font at 400 px for the whole line (the
words joined by single spaces): its left, top, right and bottom relative to the text's origin
and baseline (§7.3).

**Steps.**

1. Logo: height *lh* = logo size × H (0 without a logo); width *lw* = *lh* × *a*.
2. Words are drawn when they are shown and their ink has a width. Then the font size is
   *f* = font size × H, and the ink is scaled by *f* / 400. Otherwise *f* = 0 and the ink is empty.
3. Gap: *g* = gap × H when there are both a logo and drawn words, else 0.
4. Direction: `row` and `column` as named; `auto` is a row when W ≥ 1.25 × H, else a column.
5. Group size:
   - row: width = *lw* + *g* + ink width; height = max(*lh*, ink height);
   - column: width = max(*lw*, ink width); height = *lh* + *g* + ink height.
   If either is 0 nothing is drawn.
6. Fit: *k* = min(1, 0.92 W / group width, 0.92 H / group height). When *k* < 1, the logo, the
   font size, the gap and the ink are all multiplied by *k*: the group shrinks as a whole to keep
   4% of the card clear on every side. A group that fits is never enlarged.
7. Place, with the group centred on the card:
   - row: the group's left edge is at (W − group width) / 2. The logo is centred vertically on
     the card. The words' ink starts *g* after the logo's right edge, and the ink is centred
     vertically on the card (the baseline is at H/2 − (ink top + ink bottom) / 2);
   - column: the group's top edge is at (H − group height) / 2. The logo is centred horizontally,
     at the top of the group. The words' ink top is *g* under the logo, and the ink is centred
     horizontally.

Consequences an author can rely on:

- with the words hidden, the logo keeps its size and is centred alone;
- because ink, not the font's line box, is centred, words without ascenders or descenders sit
  where they look centred;
- the same file lays out sensibly on 16:9 and square cards (`auto`);
- turning the background on or off moves nothing.

## 7. Drawing

Q Launcher draws a `.qicon` into a W × H ARGB bitmap, in this order.

### 7.1 Background

Drawn only when the look is not transparent and has a background colour:

- with a bottom colour: a vertical linear gradient from the background colour at y = 0 to the
  bottom colour at y = H, clamped, across the whole bitmap;
- otherwise the background colour fills the bitmap.

Anything not drawn stays fully transparent; on an opaque look without a colour, the card's own
background shows through (§10.6).

### 7.2 Logo and shadow

The logo is drawn into its placed rectangle with bilinear filtering. Before that, the decoded
picture is halved repeatedly for as long as half of it would still be at least twice the size it
is drawn at, so it is never scaled down by more than four times in one step.

When the look has a shadow, it is drawn first, under the logo:

1. the logo is scaled to exactly the size it is drawn at;
2. its alpha channel is taken and blurred with a normal Gaussian blur of radius *r* = blur × H′,
   where H′ is H multiplied by the fit factor *k* of §6 (the shadow shrinks with the group). A
   radius under half a pixel is not blurred;
3. the blurred alpha is filled with the shadow colour (whose alpha scales it) and drawn at the
   logo's position, moved down by shadow-y × H′.

The shadow is drawn for the logo only, never for the words.

### 7.3 Words

The line is the words joined by single spaces. Its ink is measured once, with the chosen
typeface at 400 px, using the font's real glyph bounds (`Paint.getTextBounds`), and scaled for
layout (§6). Each word is then drawn at the layout's font size, on the layout's baseline, at
x = text origin + the advance of the line up to that word, so kerning and spacing are those of
the whole line. Text is drawn anti-aliased, with sub-pixel positioning and linear (unhinted)
metrics. Each word gets its own colour (§5.2), alpha included.

Words are laid out left to right in file order. Right-to-left scripts are shaped within a word,
but the order of words is not reversed.

### 7.4 Size and resolution

- Q Launcher draws each `.qicon` at the size the image is laid out at on screen (the card, a
  preset thumbnail, a gallery tile). When only one side is known, the other follows 16:9; when
  neither is, 640 × 360. The longer side is at most 1920 pixels (both sides shrink together).
- The logo picture is decoded with a power-of-two sample size chosen so that its longer side,
  halved once more, would be under 1024 pixels: a 4000-pixel logo is decoded at 2000 pixels, a
  1254-pixel one at full size.
- Drawn bitmaps are cached by the file's path, modification time and length, the style and the
  size, so a change to any of them draws anew. Decoded files (logo and fonts) are kept in a 24 MiB
  cache.

## 8. Fonts

A font name (in `<text font>` or a preset's `font`) is resolved in this order:

1. **A font file in the archive** — a name matching `.*\.(ttf|otf)` ignoring case. Its bytes are
   written once to the app's cache, under their SHA-1, and loaded from there. The file is used as
   it is; `weight` does not change it, and the default instance of a variable font is what shows.
2. **Q Launcher's own font** — an absent name, an empty one or `default` (any case): DM Sans.
3. **An Android system family** — one of `casual`, `cursive`, `monospace`, `sans-serif-thin`,
   `sans-serif-light`, `sans-serif`, `sans-serif-medium`, `sans-serif-black`,
   `sans-serif-condensed-light`, `sans-serif-condensed`, `sans-serif-smallcaps`, `serif`,
   `serif-monospace`, ignoring case.
4. **A Google Fonts family** — any other name, e.g. `Inter`. It is downloaded with the Google
   Fonts CSS API, as TrueType, at the requested weight; if that weight is not published, regular
   (400) is used. The file is kept in the app's font folder (the one the *Font* setting uses) and
   only downloaded once. Until it can be downloaded (no network), the words are drawn in DM Sans,
   and the download is tried again the next time the icon is drawn.

For families (2–4) the weight is applied as follows: on Android 9 and later, the typeface is
created at that exact weight (synthesised when the font lacks it); before Android 9, a weight of
600 or more is bold and anything less is regular. A downloaded font at exactly the requested
weight is used as it is.

Including a font file makes the icon look the same everywhere, offline included, at the cost of
the file's size. A Google family keeps the file small. Include the font's licence with an
included font.

## 9. Presets and languages

### 9.1 How presets are offered

In *Icon style*, Q Launcher lists the presets in file order, each with a picture of it, under
their names in the app's language (§9.2):

- When the file names a default preset, only the file's presets are listed.
- Otherwise, if no preset is empty, an extra first entry, **Default** (translated), stands for
  the file's own look; picking it gives the card no style of its own.
- Otherwise (a preset is empty) that preset stands for the file's own look, and no extra entry is
  added.

The entry whose style equals the card's current style (§5.1) is ticked. After the user changes a
setting, usually none is.

### 9.2 Translated names

A language tag is normalised before it is compared: `_` becomes `-`, it is lower-cased, and a
language whose code changed is renamed: `iw` → `he`, `in` → `id`, `ji` → `yi`, `mo` → `ro`
(Android still reports the old codes). A tag must start with a 2–3 letter language and may go on
with parts of 2–8 letters or digits; anything else is an error in a `<name lang>`.

For the app's language, Q Launcher tries, in this order, the first that the preset has a name
for:

1. language-script-region (`zh-hant-tw`)
2. language-region (`pt-br`, `de-at`)
3. language-script (`zh-hant`)
4. language (`de`, `pt`, `zh`)

and otherwise shows the preset's `name`. Chinese in the Traditional script without a region is
treated as Taiwan's (`zh-tw`). So: write `pt-BR` and `pt-PT` for the two Portuguese, `zh` for
Simplified Chinese and `zh-TW` for Traditional; `de` covers every German-speaking region.

Q Launcher is translated into: `ar`, `az`, `bg`, `ca`, `cs`, `da`, `de`, `el`, `es`, `et`, `fa`,
`fi`, `fr`, `gl`, `he`, `hi`, `hr`, `hu`, `hy`, `id`, `it`, `ja`, `ka`, `ko`, `lt`, `lv`, `ms`,
`nb`, `nl`, `pl`, `pt-BR`, `pt-PT`, `ro`, `ru`, `sk`, `sl`, `sq`, `sr`, `sv`, `te`, `th`, `tr`,
`uk`, `vi`, `zh`, `zh-TW`.

Words (`<word>`) are not translated: they are the app's name as it is written.

## 10. In Q Launcher

### 10.1 Icon sets

An icon set is a GitHub repository with one folder per style under a styles folder
(`icons/styles` by default; the user can name another, or the top of the repository). Q Launcher
offers the repository's three newest releases and downloads a release's source archive, keeping
only the files directly inside each style folder. A `.qicon` file there is an icon exactly like a
`.png`:

```
icons/styles/banners/Electric Eel.qicon
icons/styles/banners/Plex.qicon
icons/styles/glossy-cartoon/Netflix-Glossy.png
```

- Files in deeper folders are ignored, as are names that are empty, `.` or `..`, start with `.`,
  or contain `\` or control characters.
- **Display name.** The file name without its extension; when more than half the files of a style
  end in the same `-Suffix` (e.g. `-Glossy`), that suffix is removed; a trailing `16x9`
  (with an optional `-` before it) is removed.
- **Matching apps.** *Change icon › (icon set)* lists the icons whose display name matches the
  app's title first. *Cards › Icon set › Match icons to apps* puts an icon on every app whose label or own title
  matches its display name. Names are compared without case, accents, spaces or punctuation (`+`
  reads as `plus`, `&` as `and`); a shorter form also counts (the part before `:`, ` - `, ` – ` or
  ` | `, or the name without a trailing `TV`, `Android TV`, `Google TV` (with or without `for`),
  `Player`, `App` or `Video`). A match needs a
  score of at least 0.8 of 1, and an `(alt)`, `(alternative)` or `(2)` version ranks just below
  the plain one.

### 10.2 Built-in icons

Q Launcher ships the `.qicon` files of the repository's `examples/qicon` folder (copied into the
app's assets under `qicons/` by the `bundleQIcons` build task). *Change icon › Built-in icons*
offers them for any card, those matching the card's title first. They are copied out to the
app's cache once per app start.

### 10.3 Putting one on a card

Choosing a `.qicon` (from an icon set or *Built-in icons*) copies it into the app's icon folder
as `set_<16 hex digits>_<milliseconds>.qicon`, so it is included in backups, outlives the icon
set, and survives the set being removed. *Change icon › Reset* (and *Cards › Icon set › Reset
icons to default*) deletes that copy.

The card's style is kept when its `.qicon` is replaced by another `.qicon` (the same app in
another style of the set); it is dropped when the card gets any other kind of icon or none.

A `.qicon` cannot be chosen through *Change icon › From picture* or *Other location*, which offer
pictures only.

### 10.4 The card's style

A card's style is stored with its other customisations (`ItemOverride.iconStyle` in
`items.json`), and so is backed up and restored. As JSON, absent fields are "as the file says":

```json
{"showText": true, "logoScale": 140, "textScale": 55, "transparent": true,
 "wordColors": {"0": -65536, "1": -16711936}, "shadow": true}
```

Colours are ARGB as signed 32-bit integers. `wordColors` is keyed by word position from 0.

### 10.5 *Icon style*

A card whose icon is a `.qicon` shows **Icon style** in its menu (long-press OK), under
*Appearance*, in place of *Crop to fill*. It has:

| Row | Shown when | Enabled when | Does |
|---|---|---|---|
| Presets (each with a picture) | the file has presets | always | §9.1 |
| Show text | the file has words | always | `showText` |
| Logo size | the file has a logo | always | `logoScale`, 50–200% in 5% steps |
| Logo shadow | the logo has a `shadow` | always | `shadow` |
| Text size | the file has words | words are shown | `textScale`, 50–200% in 5% steps |
| Transparent background | always | always | `transparent` |
| Background color | always | not transparent | `background` (replaces any gradient) |
| Text color | the file has words | words are shown | `textColor`; also clears every word's own colour |
| Color of "*word*" (one per word) | the file has two words or more | words are shown | `wordColors` |
| Reset | always | the card's style differs from the default | gives the card no style of its own |

Rows that do not apply are greyed out rather than removed, so no row ever moves. The sliders
show the exact percentage even when a preset set one between steps (e.g. 102%).

### 10.6 How the card shows it

- A `.qicon` always fills its card: it is drawn at the card's size, so there is nothing to crop
  or inset.
- **Transparent look:** the card draws no background of its own, and no focus glow or drop shadow
  (a glow would show the card's outline around nothing). The zoom and the title still mark the
  focused card.
- **Opaque look:** the card is like any other: its rounded corners clip the background, and it
  glows when focused. With no background colour in the look, the card's own colour (*Cards ›
  Background color*) shows.
- The icon-pack tint (*Cards › Custom icon tint*, used with an icon pack) is not applied: a
  `.qicon` has its own colours.
- The title under the focused card is unchanged.

### 10.7 When a file cannot be read

A file that breaks any *must* of this document (not a zip, no `icon.xml`, invalid XML, a value
out of range, a missing logo or font, over a limit) is unreadable. Its card then shows the app's
title on the card's background, as for any icon that cannot be loaded, and Q Launcher logs the
reason under the tag `QLQIcon`:

```
adb logcat -s QLQIcon
```

A font family that cannot be downloaded does not make a file unreadable (§8).

## 11. Authoring checklist

1. Crop the logo picture to the mark, transparent around it; 512–1024 px on its longer side.
2. Write `icon.xml`. Set sizes against a 16:9 card first: `<logo size>` around 0.5–0.6,
   `<text size>` around 0.15–0.17 for a one-line name.
3. Decide the default look: the file's own look, or a preset named in `<presets default>`.
4. Add presets for the variants you would otherwise draw as separate pictures: with and without
   words, transparent and on a background, larger or smaller.
5. Translate the preset names (`<name lang>`), at least for the languages your users speak.
6. Choose the font: include it (with its licence) to look the same everywhere, or name a Google
   Fonts family to keep the file small.
7. Zip the folder's *contents* (§3.2) into `<App name>.qicon`.
8. Try it on a 16:9 card and a square one, with words on and off, transparent and not.

## 12. Known limitations

- One logo per file; presets cannot switch to another picture.
- Backgrounds are a colour or a two-colour vertical gradient; no other gradients, images or
  borders.
- Words are one line, left to right; there is no wrapping, letter spacing or per-word font.
- Only the logo has a shadow.
- A variable font in the archive is shown at its default instance.
- Card-level changes cannot change the font, the weight or the gap (presets can).
- `version` is not read; a future version that changes the meaning of existing attributes would
  be misread by this one.
