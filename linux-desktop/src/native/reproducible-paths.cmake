# SPDX-License-Identifier: GPL-3.0-or-later
# Map __FILE__ and debug paths at compilation, including vendored static objects.
# Keep useful relative assertion locations without exposing the checkout owner.
if(NOT DELOS_REPO_ROOT OR NOT IS_ABSOLUTE "${DELOS_REPO_ROOT}")
    message(FATAL_ERROR "Reproducible native builds require an absolute source root")
endif()
if(NOT CMAKE_C_COMPILER_ID MATCHES "^(GNU|Clang)$" OR
   NOT CMAKE_CXX_COMPILER_ID MATCHES "^(GNU|Clang)$")
    message(FATAL_ERROR "The native compiler must support -ffile-prefix-map")
endif()
add_compile_options("-ffile-prefix-map=${DELOS_REPO_ROOT}=.")
