# FotoSlide

Sort the photos on your own Nextcloud into albums by swiping. An open-source Android app inspired by Slidebox.

*Nederlands: sorteer de foto's op je eigen Nextcloud in albums door te swipen. De app is er in het Nederlands en Engels.*

- **Swipe left or right** to go through your photos and videos, **tap an album** to sort, **swipe up** to delete.
- Or switch to the **grid** to select many at once: hold a photo and slide on, then tap an album or the bin.
- Videos show their first frame, for which only a small part is fetched, and have controls to pause, skip and drag through them.
- Share a photo, a video or a whole selection with any other app. From Nextcloud that is the original file, including the place it was taken if the camera stored that.
- Tap the date to jump to another month or year.
- Goes easy on small servers: a few previews at a time, and albums are only read again when they changed.
- Everything can be undone. Photos you swipe away wait in a review list; nothing is deleted until you confirm, and then it goes to Nextcloud's trash bin.
- Choose what to go through: photos that aren't in any album yet, all photos, or one album. It goes back to where you were by itself, even when that photo has been sorted or deleted since. Photos are in order of when they were taken.
- Choose which albums are in the bar to sort with, and hide the ones you no longer add to.
- Manage Nextcloud Photos albums: create, rename, delete, take photos out. Photos stay in the folder they are in.
- Also sorts photos on the phone itself; there an album is a folder.
- On an unfolded foldable or a tablet the albums stand in a column beside the photo.
- No tracking and no server in between: the app talks only to your Nextcloud.
- Can be locked with your fingerprint or the phone's screen lock. It locks when the app starts, and after a minute away.
- Lost your phone? *Settings > Security > Wipe device* in Nextcloud also empties FotoSlide, the next time it is opened with a connection. The phone's own photos stay.
- Warns before signing in when a server sends you to another address than the one you typed.

**Status:** early version. Try it on a folder with copies first.

## Install

Download the APK from [Releases](../../releases) and open it on your phone (Android 11 or newer). [Obtainium](https://obtainium.imranr.dev) can keep it up to date.

You sign in on your own server's page. FotoSlide gets an app password, which you can withdraw in Nextcloud under *Settings > Security*. The server needs the Photos app for albums, and the Deleted files app for a trash bin.

## Build

JDK 17 and the Android SDK (platform 37.1):

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

A release is built and signed by GitHub Actions when a tag such as `v0.1.0` is pushed. It needs these repository secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`.

Every build, and a weekly check, looks up the libraries in the app at [osv.dev](https://osv.dev) and fails when one has a known flaw. To build with a flaw anyway, name it in `.github/accepted-flaws.txt` with the reason.

## Good to know

- Nextcloud documents WebDAV for files, not for albums. FotoSlide uses the album calls that Nextcloud's own Photos app uses, so a future Nextcloud version may need an update of the app.
- Nextcloud only lets you put your own files in an album, not files others shared with you.

## Licence

[GPL-3.0](LICENSE). The Nextcloud connection is adapted from [nc-media-provider](https://github.com/keithvassallomt/nc-media-provider) by Keith Vassallo ([MIT](third_party/nc-media-provider-LICENSE.txt)). The typeface is [Outfit](https://github.com/Outfitio/Outfit-Fonts) ([OFL](third_party/outfit/OFL.txt)), the line icons are after [Lucide](https://lucide.dev) ([ISC](third_party/lucide/LICENSE)), and the blur behind the dock is [Haze](https://github.com/chrisbanes/haze) (Apache-2.0). Not affiliated with Nextcloud GmbH or Slidebox.
