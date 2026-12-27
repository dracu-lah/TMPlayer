#!/bin/bash
# The end to end tests' files (webapp/e2e/media). The script is shared with the playback matrix.
exec "$(dirname "$0")/../../testmedia/make-media.sh" web
