Push everything inside the blockon-v1.1.0 folder (including .github, without the outer folder)
to the main branch of github.com/miskatulmiskat/blockon.

Rules:
1. First check that these 4 repo secrets exist: BLOCKON_KEYSTORE_BASE64, BLOCKON_KEYSTORE_PASSWORD,
   BLOCKON_KEY_ALIAS, BLOCKON_KEY_PASSWORD. If any is missing, STOP and tell me before pushing.
   Never create a new signing key without asking me.
2. Optional art: create 3 square 512x512 PNG images in the same style as the existing warrior art
   (app/src/main/assets/warrior_*.b64 are base64 images), dark background, orange accents, no text:
   app/src/main/assets/warrior_knight.png, warrior_champion.png, warrior_guardian.png.
   The code already loads these names. If you cannot make them, skip this step.
3. Watch the GitHub Actions build. If it fails, fix only compile errors with the smallest change.
   Do not remove features, do not change blocking logic, applicationId or signing,
   and never add the INTERNET permission.
4. When it passes, give me the APK link and a list of every file you changed and why.
