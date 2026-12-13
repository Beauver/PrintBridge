package com.beauver.printbridge.settings;

import com.beauver.printbridge.settings.printer.PrinterSettings;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * The server slicing settings as the slicing code uses them.
 *
 * @param printers       the owned printers, in the order they were added
 * @param defaultPrinter for STL files and projects made for a printer that isn't owned; {@code null} without printers
 * @param webSlicer      who may use the web slicer (#108) as saved; see {@link #webSlicerAvailable}
 * @param saveGcode      whether slices keep their G-code for the admin to download (#112)
 */
public record SlicingSettings(
        boolean enabled,
        Duration timeout,
        List<PrinterSettings> printers,
        PrinterSettings defaultPrinter,
        WebSlicerAccess webSlicer,
        boolean saveGcode) {

    /** Whether someone with this role may use the web slicer now: it needs server slicing on. */
    public boolean webSlicerAvailable(boolean admin) {
        return enabled && webSlicer.allows(admin);
    }

    /**
     * The printer the fit check and the preview bed use: the one a file was sliced for while it
     * is still owned, else the default printer; empty without printers.
     *
     * @param slicedFor printer of a finished server slicing result; {@code null} when not sliced
     */
    public Optional<PrinterSettings> fitPrinter(String slicedFor) {
        return printer(slicedFor).or(() -> Optional.ofNullable(defaultPrinter));
    }

    /** The owned printer of this model (case-insensitive), if any. */
    public Optional<PrinterSettings> printer(String model) {
        return printers.stream().filter(printer -> printer.isModel(model)).findFirst();
    }
}
