{{- define "pulseops.secretName" -}}
{{- if .Values.secrets.create -}}
pulseops-secrets
{{- else -}}
{{ .Values.secrets.existingSecret }}
{{- end -}}
{{- end -}}

{{- define "pulseops.fqdn" -}}
{{- printf "%s.%s.svc.cluster.local" .name .namespace -}}
{{- end -}}

{{- define "pulseops.image" -}}
{{- printf "%s/pulseops-%s:%s" .root.Values.global.imageRegistry .name .root.Values.global.imageTag -}}
{{- end -}}

{{- define "pulseops.commonLabels" -}}
app.kubernetes.io/part-of: pulseops
app.kubernetes.io/managed-by: {{ .Release.Service }}
helm.sh/chart: {{ printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" }}
{{- end -}}
