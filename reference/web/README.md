# The browser version

This is Countermand 2.0.0 as a browser game, with the Android WebView and Electron wrappers it shipped in. It is complete and playable, and it is the reference that the Kotlin rules in `core/` are checked against. It will be removed when the native game can do everything it can.

```
npm install
node build.mjs            # dist/index.html (one file) and docs/ (the same game as a small website)
node tests/rules.mjs      # the rules
node tests/bal.mjs        # bot matches on every map
node tests/golden.mjs out # records matches and exports data for the Kotlin tests, see docs/Porting.md
python3 tests/uitest.py   # the interface, with a mouse and with fingers (Playwright)
```

The signing key for the Android wrapper is not in the repository.
