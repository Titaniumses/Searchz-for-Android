package app.searchbridge.browser;

import android.app.Activity;
import android.os.Build;

/** Registers the background Android can draw before the process starts. */
final class StartingScreen {
    private static final int[][] SYSTEM_STYLES = {
            {
                    R.style.Theme_Search_Starting_System_LightDark,
                    R.style.Theme_Search_Starting_System_LightRosewood,
                    R.style.Theme_Search_Starting_System_LightForest,
                    R.style.Theme_Search_Starting_System_LightOcean,
                    R.style.Theme_Search_Starting_System_LightTwilight,
                    R.style.Theme_Search_Starting_System_LightAubergine,
                    R.style.Theme_Search_Starting_System_LightAmoled,
            },
            {
                    R.style.Theme_Search_Starting_System_ParchmentDark,
                    R.style.Theme_Search_Starting_System_ParchmentRosewood,
                    R.style.Theme_Search_Starting_System_ParchmentForest,
                    R.style.Theme_Search_Starting_System_ParchmentOcean,
                    R.style.Theme_Search_Starting_System_ParchmentTwilight,
                    R.style.Theme_Search_Starting_System_ParchmentAubergine,
                    R.style.Theme_Search_Starting_System_ParchmentAmoled,
            },
            {
                    R.style.Theme_Search_Starting_System_TerracottaDark,
                    R.style.Theme_Search_Starting_System_TerracottaRosewood,
                    R.style.Theme_Search_Starting_System_TerracottaForest,
                    R.style.Theme_Search_Starting_System_TerracottaOcean,
                    R.style.Theme_Search_Starting_System_TerracottaTwilight,
                    R.style.Theme_Search_Starting_System_TerracottaAubergine,
                    R.style.Theme_Search_Starting_System_TerracottaAmoled,
            },
            {
                    R.style.Theme_Search_Starting_System_SageDark,
                    R.style.Theme_Search_Starting_System_SageRosewood,
                    R.style.Theme_Search_Starting_System_SageForest,
                    R.style.Theme_Search_Starting_System_SageOcean,
                    R.style.Theme_Search_Starting_System_SageTwilight,
                    R.style.Theme_Search_Starting_System_SageAubergine,
                    R.style.Theme_Search_Starting_System_SageAmoled,
            },
            {
                    R.style.Theme_Search_Starting_System_GlacierDark,
                    R.style.Theme_Search_Starting_System_GlacierRosewood,
                    R.style.Theme_Search_Starting_System_GlacierForest,
                    R.style.Theme_Search_Starting_System_GlacierOcean,
                    R.style.Theme_Search_Starting_System_GlacierTwilight,
                    R.style.Theme_Search_Starting_System_GlacierAubergine,
                    R.style.Theme_Search_Starting_System_GlacierAmoled,
            },
            {
                    R.style.Theme_Search_Starting_System_LavenderDark,
                    R.style.Theme_Search_Starting_System_LavenderRosewood,
                    R.style.Theme_Search_Starting_System_LavenderForest,
                    R.style.Theme_Search_Starting_System_LavenderOcean,
                    R.style.Theme_Search_Starting_System_LavenderTwilight,
                    R.style.Theme_Search_Starting_System_LavenderAubergine,
                    R.style.Theme_Search_Starting_System_LavenderAmoled,
            },
    };
    private static int registeredStyle;

    private StartingScreen() { }

    static void rememberDefault(Activity activity) {
        register(activity, R.style.Theme_Search_Starting);
    }

    static void remember(Activity activity, AppSettings settings) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        int style = settings.followsSystem()
                ? SYSTEM_STYLES[lightIndex(settings.activeLook(false))][darkIndex(settings.activeLook(true))]
                : forPalette(settings.activeLook(settings.isDark(activity.getResources().getConfiguration())));
        register(activity, style);
    }

    private static void register(Activity activity, int style) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || registeredStyle == style) return;
        // Android persists this resource name for the next launch, even after a process restart.
        activity.getSplashScreen().setSplashScreenTheme(style);
        registeredStyle = style;
    }

    private static int forPalette(AppSettings.Look look) {
        return switch (look) {
            case LIGHT -> R.style.Theme_Search_Starting_Light;
            case PARCHMENT -> R.style.Theme_Search_Starting_Parchment;
            case TERRACOTTA -> R.style.Theme_Search_Starting_Terracotta;
            case SAGE -> R.style.Theme_Search_Starting_Sage;
            case GLACIER -> R.style.Theme_Search_Starting_Glacier;
            case LAVENDER -> R.style.Theme_Search_Starting_Lavender;
            case DARK -> R.style.Theme_Search_Starting;
            case ROSEWOOD -> R.style.Theme_Search_Starting_Rosewood;
            case FOREST -> R.style.Theme_Search_Starting_Forest;
            case OCEAN -> R.style.Theme_Search_Starting_Ocean;
            case TWILIGHT -> R.style.Theme_Search_Starting_Twilight;
            case AUBERGINE -> R.style.Theme_Search_Starting_Aubergine;
            case AMOLED -> R.style.Theme_Search_Starting_Amoled;
            case SYSTEM -> R.style.Theme_Search_Starting;
        };
    }

    private static int lightIndex(AppSettings.Look look) {
        return switch (look) {
            case PARCHMENT -> 1;
            case TERRACOTTA -> 2;
            case SAGE -> 3;
            case GLACIER -> 4;
            case LAVENDER -> 5;
            default -> 0;
        };
    }

    private static int darkIndex(AppSettings.Look look) {
        return switch (look) {
            case ROSEWOOD -> 1;
            case FOREST -> 2;
            case OCEAN -> 3;
            case TWILIGHT -> 4;
            case AUBERGINE -> 5;
            case AMOLED -> 6;
            default -> 0;
        };
    }
}
