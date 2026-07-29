package com.creep33.burpcem.ui;

import com.creep33.burpcem.core.ExtensionManager;
import com.creep33.burpcem.model.InstalledExtension;

import javax.swing.table.AbstractTableModel;
import java.util.List;

/** Table backing the manager tab. Read-only except for the auto-update flag. */
final class ExtensionsTableModel extends AbstractTableModel {

    static final int COL_NAME = 0;
    static final int COL_REPO = 1;
    static final int COL_TYPE = 2;
    static final int COL_INSTALLED = 3;
    static final int COL_LATEST = 4;
    static final int COL_STATUS = 5;
    static final int COL_AUTO = 6;
    static final int COL_IN_BURP = 7;

    private static final String[] COLUMNS = {
            "Name", "Repository", "Type", "Installed", "Latest", "Status", "Auto-update", "In Burp"
    };

    private final ExtensionManager manager;
    private List<InstalledExtension> rows = List.of();

    ExtensionsTableModel(ExtensionManager manager) {
        this.manager = manager;
    }

    void setRows(List<InstalledExtension> rows) {
        this.rows = rows == null ? List.of() : rows;
        fireTableDataChanged();
    }

    InstalledExtension rowAt(int index) {
        if (index < 0 || index >= rows.size()) {
            return null;
        }
        return rows.get(index);
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public Class<?> getColumnClass(int column) {
        return column == COL_AUTO ? Boolean.class : String.class;
    }

    @Override
    public boolean isCellEditable(int row, int column) {
        // "In Burp" reports what Burp's extension list says; it is not a switch.
        // Changing it would mean rewriting the whole list and reloading every
        // extension, which is far too much to hang off a stray click on a row.
        // Use the "Register with Burp" button for that.
        return column == COL_AUTO;
    }

    @Override
    public Object getValueAt(int row, int column) {
        InstalledExtension extension = rows.get(row);
        switch (column) {
            case COL_NAME:
                return extension.displayName();
            case COL_REPO:
                return extension.owner() + "/" + extension.repo();
            case COL_TYPE:
                return extension.extensionType().burpValue();
            case COL_INSTALLED:
                return nullSafe(extension.installedVersion());
            case COL_LATEST:
                return nullSafe(extension.latestKnownVersion());
            case COL_STATUS:
                return extension.status().label();
            case COL_AUTO:
                return extension.autoUpdate();
            case COL_IN_BURP:
                return registrationLabel(extension);
            default:
                return "";
        }
    }

    /** Never claims "No" when the answer is simply not known. */
    private String registrationLabel(InstalledExtension extension) {
        Boolean registered = manager.isRegistered(extension);
        if (registered == null) {
            return "?";
        }
        return registered ? "Yes" : "No";
    }

    @Override
    public void setValueAt(Object value, int row, int column) {
        if (column != COL_AUTO) {
            return;
        }
        InstalledExtension extension = rows.get(row);
        boolean flag = Boolean.TRUE.equals(value);
        manager.submit(() -> manager.updateEntry(extension.id(), stored -> stored.setAutoUpdate(flag)));
    }

    private static String nullSafe(String value) {
        return value == null ? "-" : value;
    }
}
