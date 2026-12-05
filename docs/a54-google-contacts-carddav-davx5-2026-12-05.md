# Google Contacts on the A54 through CardDAV (DAVx⁵)

This records the working recovery path for Google contacts on the rooted Galaxy A54 when the built-in Google contacts sync adapter is unavailable. It deliberately contains no account address, OAuth token, contact data, or exported VCF.

## What was observed

- The phone is a Galaxy A54 (`SM-A546E`) using microG for Google services.
- The microG Google Contacts sync adapter did not perform a sync. Its log reported the adapter method as unimplemented, so adding the Google account alone left Google Contacts empty.
- DAVx⁵ CardDAV sync successfully populated the Android Contacts provider. The Google Contacts app showed the synced list; Android's Contacts provider reported 99 contact rows at the time of this run.
- DAVx⁵ was version `4.5.22-ose` (version code `405220004`), package `at.bitfire.davdroid`.
- DAVx⁵'s Google integration uses OAuth and Google's CardDAV endpoint. The tested-with instructions are at [DAVx⁵: Google](https://www.davx5.com/tested-with/google/). The upstream open-source release is at [DAVx⁵-ose releases](https://github.com/bitfireAT/davx5-ose/releases).

## Repeat the setup

1. Install the official DAVx⁵-ose release from the upstream GitHub release page. Do not use a repackaged APK. At the time of this setup, the installed release was `4.5.22-ose`.
2. Open DAVx⁵ and add an account using its **Google** / **Google Contacts and Calendar** account option. Complete the Google OAuth flow in the browser/system account screen. Do not choose generic username/password CardDAV authentication.
3. Grant Contacts/account access when Android asks. Calendar access is optional; deny it if only contacts are needed.
4. In the new DAVx⁵ account, enable the **My Contacts** address book for CardDAV synchronization. Start **Synchronize now** and wait for the sync result to finish.
5. Open Google Contacts and confirm the list appears. Optionally verify the Contacts provider's visible contact count with:

   ```powershell
   adb shell content query --uri content://com.android.contacts/contacts --projection _id:display_name
   ```

6. Leave DAVx⁵ installed and its contacts sync enabled for continued synchronization. Google contacts remain in Google's cloud; DAVx⁵ is the local sync bridge needed on this microG setup.

## Remove DAVx⁵

Uninstalling DAVx⁵ removes the CardDAV sync service and stops future synchronization. The synchronized contacts belong to DAVx⁵'s Android account on the phone, so they may disappear from the phone's Contacts app when Android removes that account. They remain in the Google account's cloud address book.

Before uninstalling, export the DAVx⁵ address book from Google Contacts: **Organize → Export to file → select the DAVx⁵ Address Book → Export → save `contacts.vcf`**. Keep the VCF private; it contains personal contact information. The export used for this run was copied to the PC's Downloads folder and verified to contain 99 vCards. It is intentionally kept out of this repository.

To uninstall through ADB:

```powershell
adb uninstall at.bitfire.davdroid
```

To restore contacts locally after uninstall, import the saved VCF using Google Contacts → **Organize → Import from file**. This restores a local copy but does not resume Google synchronization. To resume sync, reinstall DAVx⁵ and repeat the setup above.

## Scope and safety notes

- Do not reset the phone, clear Contacts Storage, or edit Android's account database to troubleshoot this sync path.
- Do not commit a VCF, OAuth credentials, account identifiers, or contact-provider dumps to GitHub.
- Calendar sync was not needed for contacts and was left disabled during the contacts-only setup.
- The DAVx⁵ account is a CardDAV address book, not the microG Google sync adapter. Seeing contacts on the phone after import does not mean native Google sync has started working.
