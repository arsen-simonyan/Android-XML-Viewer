// Run with cscript on the build host. These entries belong to the MSI executable component.
var msi = new ActiveXObject("WindowsInstaller.Installer").OpenDatabase(WScript.Arguments(0), 1);
var files = msi.OpenView("SELECT `File`, `Component_`, `FileName` FROM `File`");
files.Execute();
var executable = null;
for (var row = files.Fetch(); row != null; row = files.Fetch()) {
    if (row.StringData(3).split("|").pop().toLowerCase() === "android xml viewer.exe") {
        executable = { id: row.StringData(1), component: row.StringData(2) };
        break;
    }
}
files.Close();
if (executable == null) throw new Error("The Android XML Viewer launcher could not be located in the MSI.");

function quote(text) {
    return "'" + text.replace(/'/g, "''") + "'";
}

function registry(id, key, name, value) {
    // Use MSI SQL literals for the registry table fields.
    var sql = "INSERT INTO `Registry` (`Registry`, `Root`, `Key`, `Name`, `Value`, `Component_`) VALUES (" +
        quote(id) + ", 1, " + quote(key) + ", " + quote(name || "") + ", " +
        quote(value) + ", " + quote(executable.component) + ")";
    var view = msi.OpenView(sql);
    view.Execute();
    view.Close();
}

var base = "Software\\Classes\\Applications\\Android XML Viewer.exe";
registry("XmlViewerRegistrationKey", base, "*", "");
registry("XmlViewerFriendlyName", base, "FriendlyAppName", "Android XML Viewer");
registry("XmlViewerOpenCommand", base + "\\shell\\open\\command", null, '"[#' + executable.id + ']" "%1"');
registry("XmlViewerSupportedXml", base + "\\SupportedTypes", ".xml", "");
registry("XmlViewerSupportedSvg", base + "\\SupportedTypes", ".svg", "");
msi.Commit();
