# Shared files

What the [web app](../README.md#desktop-in-development) and the [Android app](../android/SPEC.md) both use. This is the only copy in git: a change here reaches both apps, so run the checks of both.

- `models/`: the ball detector models and their class names, written by [training](../training/README.md). Only `ball-*.onnx` is committed.
- `sounds/`: the arcade sound effects.
- `ballClasses.json`: the ball colors in class ID order. Only append to it: labels and models refer to the positions.
- `golden/`: results of the web app's code that the Android tests must match ([details](golden/README.md)).

The web build copies `models/` and `sounds/` into its output (`sharedAssetsPlugin.ts`), and the Android build copies them into the app (`copySharedAssets`).
