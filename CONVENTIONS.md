# Code conventions

This document complements `CONTRIBUTING.md` and defines the architectural and coding standards for Voidbox Android.

## 1. Project structure

The project is divided into three Gradle modules:

- `presentation` — UI and screen logic.
- `domain` — use cases, models and exceptions.
- `data` — storage, databases and encryption.

The `domain` and `data` modules are organised by component type. The `presentation` module is organised by feature.

### Package organisation

- Keep components used by a single feature within its feature package.
- Place components used by multiple features in the appropriate shared packages.
- Do not introduce direct dependencies between feature packages. Move shared components to the appropriate shared package instead.
- Keep shared screen infrastructure in the `screen` package.
- Keep Android resources in the corresponding module's `res` directory.
- A screen moves into its feature package in the task that moves it to a ViewModel. Screens not yet moved stay in `presenter` and `ui`.
- Classes whose names end as listed in the coverage filter of `presentation/build.gradle` are left out of the coverage report. Use these endings only for screen classes.

## 2. Screen architecture

Screen architecture follows the principles of the [official Android architecture guide](https://developer.android.com/topic/architecture), while retaining Views and Dagger. Any deviations from these principles must be documented and justified here.

### Responsibilities

- The ViewModel owns the screen state, starts operations and tracks their progress, results and errors. It also holds pending UI requests, such as open dialogs and awaited results.
- Separate components handle file, network, database and system service operations. The ViewModel delegates work to them.
- Activities, Fragments and Views render state, forward events to the ViewModel and handle UI concerns: localisation, formatting, image decoding, navigation, toasts and snackbars.
- A re-created screen renders the existing ViewModel state without reloading data or restarting operations.
- Preferences managed by the preference library remain its responsibility.

### ViewModel

- Use one `ScreenViewModel<S>` per screen.
- Represent screen state as a single immutable class managed exclusively by the ViewModel.
- Create the ViewModel in the Activity's `setupView()` using a private factory obtained through `viewModelComponent()`.
- Declare a dedicated `…ViewModelFactory()` for each screen in `ViewModelComponent`.
- Fragments obtain the ViewModel through `activityViewModels()` without additional arguments or casting the Activity.
- Do not override `defaultViewModelProviderFactory`, as the default factory is also used by third-party libraries.
- Do not hold references to Activity, Fragment, View or Context in the ViewModel.
- Keep state used exclusively by an individual View within that View unless it must survive screen re-creation.
- Split complex logic into separate components by responsibility.
- Do not mix a Presenter and a ViewModel within the same screen.

### State rendering

- Render screen state through `renderWhileStarted`, in the Activity and in each Fragment that draws from the state.
- Screens must not select their own coroutine dispatcher.
- State rendering must be idempotent.
- Vault locking and operation completion that closes the screen are handled regardless of screen visibility. Both are deliberate exceptions to the Android guide. Vault locking requires immediate closure for security reasons. Handling completion in the background is temporary until #164. All other states are handled only while the screen is visible.
- Represent one-off actions, including errors and messages, as state and acknowledge them after handling. Do not use event channels.
- Represent screen closure as a terminal state.
- Keep errors as exception objects in state. Resolve localised messages through `ExceptionHandlers` when displaying them.

### Dialogs

- Render dialogs from screen state through `renderDialog`.
- Assign each dialog its own tag.
- Only the Activity shows and dismisses dialogs.
- Return results through the Fragment Result API for every dismissal path and pass them to the ViewModel.
- Do not lock screen orientation for dialogs.
- Do not show dialogs while the screen is in the background.

### Operations

- Run use cases through `runUseCase` and the cancellable `execute` method.
- Run local file operations through `runFileWork`.
- Screens do not call operation classes directly. `OperationRunner` manages thread dispatching. This differs from the Android guide's recommendation for main-safe components because the classes inherited from Cryptomator use blocking operations.
- Use both mechanisms within `attempt` in `viewModelScope`.
- Do not treat cancellation as a failure.
- Use `run(callback)` only in presenters.
- Determine whether an operation may be started again from screen state.
- Cancel operations when the ViewModel is cleared or the vault locks, not when the screen is re-created.

### Results from other screens and the system

- Register Activity Result launchers unconditionally as properties of the Activity.
- The ViewModel records which result it is waiting for, ignores any other result and does not start the operation again until that result arrives. If the result decides something that is stored, such as a setting, decide by the stored value: the record in memory is lost when the process ends.

### Forms

- Populate the form with stored values only once, when loading completes. Keep fields disabled while loading.
- Programmatic changes must not trigger actions intended only for user input.
- Leave fields that are not sensitive to Android's own saving, so that typed text survives process death.
- After process death, a sensitive field is empty.

### Data protection

- Do not pass vault content or sensitive data to Android saved state. This includes file contents, names, paths, passwords, model objects and UI component arguments.
- Disable automatic state saving for text fields containing sensitive data using `android:saveEnabled="false"`.
- Retain the state of these fields exclusively in ViewModel memory across screen re-creation, including text, cursor position, selection and undo history.
- Capture the text field's own snapshot (the field's `onSaveInstanceState()`) in the Activity's `onDestroy()`, before calling `super.onDestroy()`, only if `isChangingConfigurations` is true. Restore the snapshot through the field's `onRestoreInstanceState()`. Capturing the snapshot in `onDestroy()` is a deliberate exception to the Android guide, ensuring that the latest input is preserved before the view is destroyed.
- Do not use a `data class` for sensitive snapshots, as the generated `toString()` could expose their contents.
- Add a short comment to code that prevents sensitive data from reaching Android saved state.
- Do not pass sensitive data in a dialog's result: an undelivered Fragment Result is written to saved state.
- Prefix values consumed by a View only once with `pending`. The screen must acknowledge consumption. Actions that depend on these values remain unavailable until they have been consumed.
- Operations must not capture sensitive data when created. Obtain the necessary data when the operation starts from a holder that is cleared when the vault locks. On a screen without a vault, clear the holder when the data is no longer needed and in `onCleared()`.

### Vault locking

- A ViewModel that handles vault content extends `VaultContentViewModel` and calls `closeWhenLocked(file)` in `init`, after its fields are set. When the vault locks, the base class cancels running operations, calls `discardContent()` and sets the terminal state `closedByLock`.
- In `discardContent()`, delete temporary plaintext files and clear sensitive data.
- Change state through `updateUnlessLocked`. Use `update` only in `onCleared()`.
- When the ViewModel is cleared, remove sensitive data and delete temporary plaintext files. Do not reset screen state.

### ViewModel method naming

- Use imperative verbs for actions: `save`, `keepField`, `keepSearch`.
- Use past participles for acknowledgements: `errorShown`, `fieldContentTaken`.
- Reserve the `on` prefix for external events: `onVaultLocked`.

## 3. Coding standards

### Platform and libraries

- Prefer standard mechanisms provided by the platform and libraries.
- Introduce custom mechanisms only when no suitable standard solution exists.
- Explain the need for a custom mechanism in the pull request.

### Comments

- The purpose of code should be clear from its structure and naming.
- Add comments where the purpose or necessity of code cannot be expressed clearly through the code itself.
- Do not include Android version numbers in comments.
- Describe each shared class in `screen` at its declaration: what it is for and what its user must provide.

### Refactoring

- Refactoring must not change user-visible behaviour. Document unavoidable changes in the pull request.
- Separate package moves from changes to logic.
- Remove unused components, parameters, resources, imports and obsolete comments as part of the same change.
- Extract shared abstractions when a second consumer appears.

### Testing

- Test meaningful behaviour rather than incidental implementation details.
- A regression test must reproduce the problem in the absence of the fix.
- Test ViewModels on the JVM using `kotlinx-coroutines-test` and a direct `OperationRunner`.
- Use `StandardTestDispatcher` as the Main dispatcher when testing behaviour after cancellation.
- Do not compare exception instances directly.
- Cover shared operation infrastructure with dedicated unit tests.
