#!/bin/sh

# Fail fast: on OpenShift the container runs as an arbitrary UID, and a
# permission error here must stop the pod instead of serving a UI that
# silently falls back to http://localhost:8080.
set -e

# Content-Security-Policy is deferred. The block below is ready to restore:
# it writes serve.json only when an issuer is set, and does not frame debezium.io.
# origin_of() {
#   printf '%s' "$1" | sed -n 's#^\(https\{0,1\}://[^/]*\).*#\1#p'
# }
#
# ISSUER_ORIGIN=$(origin_of "${OIDC_ISSUER}")
# if [ -n "$ISSUER_ORIGIN" ]; then
#   CONDUCTOR_ORIGIN=$(origin_of "${CONDUCTOR_URL}")
#   connect="'self'"
#   add_origin() {
#     origin="$1"
#     if [ -z "$origin" ]; then
#       return
#     fi
#     case " $connect " in
#       *" $origin "*) ;;
#       *) connect="$connect $origin" ;;
#     esac
#   }
#   add_origin "$CONDUCTOR_ORIGIN"
#   add_origin "$ISSUER_ORIGIN"
#
#   csp="default-src 'self'; base-uri 'self'; object-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self' data:; connect-src $connect; frame-src $ISSUER_ORIGIN; form-action 'self' $ISSUER_ORIGIN; frame-ancestors 'self'"
#
#   cat > /app/dist/serve.json <<EOF
# {
#   "headers": [
#     {
#       "source": "**",
#       "headers": [
#         {
#           "key": "Content-Security-Policy",
#           "value": "$csp"
#         }
#       ]
#     }
#   ]
# }
# EOF
# fi

# Create a configuration file with environment variables
echo "window.__ENV__ = {
  CONDUCTOR_URL: '${CONDUCTOR_URL}',
  OIDC_ISSUER: '${OIDC_ISSUER}',
  OIDC_CLIENT_ID: '${OIDC_CLIENT_ID}'
};" > /app/dist/env-config.js

# Inject the script into index.html
sed -i '/<head>/a <script src="/env-config.js"></script>' /app/dist/index.html

# Start the serve command
serve -s /app/dist -l 3000 --single
