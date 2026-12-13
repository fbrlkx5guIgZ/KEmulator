package emulator.ui;

public interface IProperty {
	String getRmsFolderPath();
	String getConfiguredRmsFolderPath();

	String getDefaultFontName();

	void setDefaultFontName(final String p0);

	void saveProperties();

	void loadProperties();

	boolean updateController();
	void controllersChanged();

	String getOldRmsPath();
}
