# The bench build only: readable profiles. Names stay and R8 does not merge classes or lambdas (it would attribute one
# composable's work to another's merged lambda class); the code still runs compiled and not debuggable.
-dontobfuscate
-dontoptimize
