# Project-specific R8 rules.

# kotlinx-datetime 0.9.0 references java.time.zone.ZoneRulesProvider in
# JvmTimeZone.toString(), which is not included in desugar_jdk_libs for minSdk 25.
-dontwarn java.time.zone.ZoneRulesProvider
