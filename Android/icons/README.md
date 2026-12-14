# Replay Android Icon Assets

Original vector assets created for **Replay** (`com.dvstudio.replay.android`) following `Android/ICON_BRIEF.md`.

## Palette & Motif
- **Environment**: Deep graphite/navy (`#101827`)
- **Primary accent**: Cyan (`#5AC8FA`) media frame & play glyph
- **Secondary accent**: Restrained violet (`#BF5AF2`) viewfinder/replay brackets
- **Typography/Gradients**: None (flat geometric shapes tuned for 48 dp legibility and adaptive masks)

## Asset Mapping

| Source Asset | Android Resource / Target | Purpose |
|---|---|---|
| `replay-icon.svg` | `Android/icons/replay-icon-512.png` | 512×512 store / README preview PNG |
| `replay-icon.svg` (foreground) | `Android/native/app/src/main/res/drawable/ic_launcher_foreground.xml` | Adaptive icon foreground (`108dp`) |
| `#101827` | `Android/native/app/src/main/res/values/colors.xml` (`icon_background`) | Adaptive icon background |
| `replay-monochrome.svg` | `Android/native/app/src/main/res/drawable/ic_launcher_monochrome.xml` | Android 13+ themed monochrome layer |
| `replay-notification.svg` | `Android/native/app/src/main/res/drawable/ic_notification.xml` | Transparent single-colour status/notification icon (`24dp`) |
| Adaptive XML | `mipmap-anydpi-v26/ic_launcher.xml`, `ic_launcher_round.xml` | Adaptive launcher with `<background>`, `<foreground>`, `<monochrome>` |
| Legacy vector fallback | `mipmap-anydpi/ic_launcher.xml`, `ic_launcher_round.xml` | Vector fallback for pre-API 26 launchers |
| Generated PNG densities | `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher*.png` | Raster launcher icons (`48, 72, 96, 144, 192 px`) |

## In-App UI Icons
In-app UI and file-type icons (image, video, audio, HTML, 3D model) continue to use **Bootstrap Icons v1.11.3** (MIT License) embedded in `Android/site/index.html` and archived in `Android/site/JS/BOOTSTRAP_ICONS_LICENSE.txt`.

## License
Original Replay icon vectors and generated PNGs are original project artwork; Bootstrap Icons remain under the MIT License.
