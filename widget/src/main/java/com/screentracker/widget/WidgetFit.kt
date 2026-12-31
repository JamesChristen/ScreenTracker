package com.screentracker.widget

/** What fits in a widget of a given height. Heights are in dp, already scaled for font size. */
internal data class WidgetFit(val compact: Boolean, val showChart: Boolean, val rows: Int) {
    companion object {
        const val PADDING = 12
        const val COMPACT_PADDING = 8
        const val GAP = 6
        const val COMPACT_GAP = 2
        const val CHART = 32

        // Line heights at font scale 1, a little generous since launchers draw text differently.
        private const val LABEL_LINE = 17
        private const val TOTAL_LINE = 33
        private const val ROW_LINE = 19
        private const val COMPACT_TOTAL_LINE = 27
        private const val COMPACT_ROW_LINE = 17

        /** Apps come before the chart: it only shows if this many of them still fit under it. */
        private const val ROWS_BEFORE_CHART = 3

        /**
         * The roomy layout if [wanted] apps fit in it, otherwise the compact one (no "Today" line,
         * smaller text) if that fits more of them.
         */
        fun of(heightDp: Float, fontScale: Float, wanted: Int, unlocks: Boolean, chart: Boolean): WidgetFit {
            fun rows(padding: Int, gap: Int, header: Int, line: Int, extra: Int = 0): Int =
                ((heightDp - 2 * padding - gap - extra - header * fontScale) / (line * fontScale)).toInt().coerceIn(0, wanted)

            val unlocksLine = if (unlocks) LABEL_LINE else 0
            val header = LABEL_LINE + TOTAL_LINE + unlocksLine
            if (chart) {
                val withChart = rows(PADDING, GAP, header, ROW_LINE, extra = CHART + GAP)
                if (withChart >= minOf(wanted, ROWS_BEFORE_CHART)) return WidgetFit(compact = false, showChart = true, withChart)
            }
            val roomy = rows(PADDING, GAP, header, ROW_LINE)
            val compact = rows(COMPACT_PADDING, COMPACT_GAP, COMPACT_TOTAL_LINE + unlocksLine, COMPACT_ROW_LINE)
            return if (compact > roomy) WidgetFit(compact = true, showChart = false, compact)
            else WidgetFit(compact = false, showChart = false, roomy)
        }
    }
}
