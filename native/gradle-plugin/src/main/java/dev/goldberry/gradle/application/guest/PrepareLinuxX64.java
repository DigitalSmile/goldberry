package dev.goldberry.gradle.application.guest;

import org.gradle.api.tasks.UntrackedTask;

/// The task type for builds that configure `goldberryPrepareLinuxX64` by class.
@UntrackedTask(because = "The worker verifies cached images and their backing files on each use")
public abstract class PrepareLinuxX64 extends PrepareLinuxGuest {}
