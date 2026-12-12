# Menus and the tray

## The tray icon

Call `ShownTray.menu(menu)` to update the menu under the current icon.
When a command requests several changes, the last request takes effect
as the outermost command finishes, even if it throws. If the desktop
cannot insert all the rows of a replacement menu, the tray removes the
partial rows. You can call `menu` again on the same icon.
