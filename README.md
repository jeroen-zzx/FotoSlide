<p align="center">
  <img src="docs/hero.png" alt="FotoSlide on a folded and an unfolded phone: a photo with the albums to sort it into">
</p>

<p align="center">
  <a href="../../releases/latest"><img src="https://img.shields.io/github/v/release/jeroen-zzx/FotoSlide?label=download&color=7E5642" alt="Latest release"></a>
  <a href="../../actions/workflows/build.yml"><img src="https://github.com/jeroen-zzx/FotoSlide/actions/workflows/build.yml/badge.svg?branch=main" alt="Build status"></a>
  <img src="https://img.shields.io/badge/Android-11%2B-7E5642" alt="Android 11 or newer">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-GPL--3.0-7E5642" alt="GPL-3.0"></a>
</p>

Thousands of photos on your own Nextcloud, and hardly any of them in an album? FotoSlide shows them one by one. Tap an album, swipe on, done. It is an open-source Android app inspired by Slidebox, and it talks only to your own server.

*Nederlands: sorteer de foto's op je eigen Nextcloud in albums door te vegen. De app is er in het Nederlands en Engels.*

## How it works

<table>
<tr>
<td width="300"><img src="docs/sorting.gif" width="280" alt="Tapping an album sorts the photo, swiping up throws one away"></td>
<td>

**Tap an album** to put the photo in it. The next one is there at once.

**Swipe left or right** to look around without changing anything.

**Swipe up** to throw a photo away. It waits in a list until you confirm.

**Pull down** to make it a favorite, the same favorites as in Nextcloud.

**Changed your mind?** Undo is always at the top.

FotoSlide starts with the photos that are not in any album yet, and goes back to where you were, even weeks later.

</td>
</tr>
</table>

## What it can do

<table>
<tr>
<td width="33%" align="center"><img src="docs/grid.png" alt="Several photos selected in the grid"></td>
<td width="33%" align="center"><img src="docs/delete.png" alt="A photo being swiped up to delete it"></td>
<td width="33%" align="center"><img src="docs/review.png" alt="The list of photos waiting to be deleted"></td>
</tr>
<tr>
<td valign="top"><b>Many at once</b><br>Hold a photo in the grid and slide on, then tap an album, the bin or share.</td>
<td valign="top"><b>Throw away in one move</b><br>Swipe up. Photos and videos work the same way.</td>
<td valign="top"><b>Nothing by accident</b><br>You check the list first. After that it goes to Nextcloud's trash bin.</td>
</tr>
<tr>
<td align="center"><img src="docs/albums.png" alt="The albums with their covers"></td>
<td align="center"><img src="docs/graphics.png" alt="The settings for how the app looks"></td>
<td rowspan="2" valign="middle">

**And also**

- Jump to any month or year
- Play videos and skip through them
- Share the originals with any app
- See the camera, settings, size and place of a photo
- Hide albums you no longer add to
- Sort the photos on the phone itself
- Lock with your fingerprint

</td>
</tr>
<tr>
<td valign="top"><b>Your Nextcloud albums</b><br>Create, rename and delete them. The photos stay in the folder they are in.</td>
<td valign="top"><b>Light that moves along</b><br>Bronze behind frosted glass, lit from where the sun is. Set it to your taste.</td>
</tr>
</table>

### Clear out what takes up space

<table>
<tr>
<td width="300"><img src="docs/filters.png" width="280" alt="Choosing which photos to see: videos, screenshots, blurry ones, or the largest first"></td>
<td>

**Largest first.** A few long videos often take more room than a thousand photos. The grid shows how much you selected.

**Only the screenshots, or only the videos.** Go through them in one go.

**Blurry photos.** FotoSlide looks for photos that are out of focus or that moved. Your phone does the looking, with small previews from your own server, and remembers what it has seen.

Before you delete, the list tells you how much space comes free.

</td>
</tr>
</table>

### Keep the best, drop the doubles

FotoSlide finds photos you have more than once, and shots that are nearly the same. Compare them side by side, or tap to swap them in the same place, and zoom in on all of them at once. The best one is suggested, you decide, and the one that stays takes over the albums of the others.

<p align="center"><img src="docs/duplicates.png" width="720" alt="Two copies of a photo side by side, with their sizes, dates and albums"></p>

### Made for foldables too

Unfold the phone, or use a tablet, and the albums stand in a column beside the photo.

<p align="center"><img src="docs/unfolded.png" width="720" alt="The grid on an unfolded phone, with the albums on the left"></p>

## Private and careful

- **No tracking and no server in between.** The app talks only to your Nextcloud.
- **It never sees your password.** You sign in on your own server's page. FotoSlide gets an app password, which you can withdraw in Nextcloud under *Settings > Security*.
- **It warns you** before signing in when a server sends you to another address than the one you typed.
- **Lost your phone?** *Settings > Security > Wipe device* in Nextcloud also empties FotoSlide, the next time it is opened with a connection. The phone's own photos stay.
- **Tried on a real Nextcloud.** Every build signs in to a fresh server, and sorts and deletes photos there, before it may become a release.
- **Easy on small servers.** It asks for a few previews at a time, and reads albums again only when they changed. Of a video it fetches just a small part to show the first frame.

## Install

1. Download the APK from [Releases](../../releases/latest) and open it on your phone (Android 11 or newer). Or add this page to [Obtainium](https://obtainium.imranr.dev), which keeps the app up to date.
2. Enter the address of your Nextcloud and sign in.
3. Start swiping.

The server needs the Photos app for albums, and the Deleted files app for a trash bin.

> [!NOTE]
> This is an early version. Try it on a folder with copies first, and [tell us](../../issues) what goes wrong.

## Good to know

- Nextcloud documents WebDAV for files, not for albums. FotoSlide uses the album calls that Nextcloud's own Photos app uses, so a future Nextcloud version may need an update of the app.
- Nextcloud only lets you put your own files in an album, not files others shared with you.
- An original you share from Nextcloud includes the place it was taken, if the camera stored that.
- For photos on the phone itself, an album is a folder. Android may ask before it lets the app mark one as a favorite, and doesn't tell the app where it was taken.
- The place of a photo is shown as coordinates. Only when you tap *Show on a map* do they go to the map app on your phone.
- FotoSlide is for sorting and clearing out. It doesn't upload photos; the Nextcloud app does that.
- Blurry photos are a suggestion. The app would rather miss one than name a sharp one, so slightly blurred photos are often left out. A portrait with a very soft background can be named by mistake. Videos, and photos smaller than 700 pixels, are skipped.
- Duplicates are found by file size, by name and by the moment they were taken, and then by comparing small previews. A copy that has another name, size and date, such as one sent through a chat app, is missed. Videos are only compared by file size. Photos that others shared with you, or that are on external storage, are left alone.

<details>
<summary><b>Build it yourself</b></summary>

JDK 17 and the Android SDK (platform 37.1):

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

To try it against a Nextcloud made for testing, with the accounts `tester` and `friend`, set `FOTOSLIDE_TEST_SERVER` and `FOTOSLIDE_TEST_PASSWORD`. Without them that test is skipped.

A release is built and signed by GitHub Actions when a tag such as `v0.1.0` is pushed. It needs these repository secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.

Every build, and a weekly check, looks up the libraries in the app at [osv.dev](https://osv.dev) and fails when one has a known flaw. To build with a flaw anyway, name it in `.github/accepted-flaws.txt` with the reason.

</details>

## Licence

[GPL-3.0](LICENSE). The Nextcloud connection is adapted from [nc-media-provider](https://github.com/keithvassallomt/nc-media-provider) by Keith Vassallo ([MIT](third_party/nc-media-provider-LICENSE.txt)). The typeface is [Outfit](https://github.com/Outfitio/Outfit-Fonts) ([OFL](third_party/outfit/OFL.txt)), the line icons are after [Lucide](https://lucide.dev) ([ISC](third_party/lucide/LICENSE)), and the blur behind the dock is [Haze](https://github.com/chrisbanes/haze) (Apache-2.0). The landscapes in the pictures above were drawn for this page. Not affiliated with Nextcloud GmbH or Slidebox.
