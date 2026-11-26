const fs = require('node:fs')
const schemas = require('../../specs/001-chain-dental-management/contracts/openapi.json').components.schemas
const names = ['InvoiceItemInput', 'InvoiceCreate', 'InvoiceReplace', 'ReceiptRequest', 'RefundRequest', 'InvoiceReview', 'InvoiceVoid', 'FinancialReplacement', 'FinancialChange', 'FinancialCorrectionRequest']
schemas.InvoiceVersion = schemas.FinancialCorrectionRequest.properties.invoiceVersions.items
schemas.FinancialCorrectionRequest.properties.invoiceVersions.items = { $ref: '#/components/schemas/InvoiceVersion' }
names.push('InvoiceVersion')
function type(schema) {
  if (schema.$ref) return schema.$ref.split('/').pop()
  if (schema.anyOf) return type(schema.anyOf.find(s => s.type !== 'null'))
  if (schema.type === 'array') return 'List<@NotNull @Valid ' + type(schema.items) + '>'
  if (schema.type === 'integer') return 'Long'
  if (schema.type === 'boolean') return 'Boolean'
  return schema.format === 'date-time' ? 'OffsetDateTime' : 'String'
}
function field(name, original, required) {
  const nullable = original.anyOf && original.anyOf.some(s => s.type === 'null'), s = original.anyOf ? original.anyOf.find(s => s.type !== 'null') : original
  let attrs = required ? ['@JsonProperty(required=true)'] : []
  if (required && !nullable) attrs.push('@NotNull')
  if (s.$ref) attrs.push('@Valid')
  if (s.type === 'array' || s.minLength !== undefined || s.maxLength !== undefined) attrs.push('@Size(' + [s.minItems !== undefined || s.minLength !== undefined ? 'min=' + (s.minItems ?? s.minLength) : '', s.maxItems !== undefined || s.maxLength !== undefined ? 'max=' + (s.maxItems ?? s.maxLength) : ''].filter(Boolean).join(',') + ')')
  if (s.pattern) attrs.push('@Pattern(regexp=' + JSON.stringify(s.pattern) + ')')
  if (s.enum || s.const) attrs.push('@Pattern(regexp=' + JSON.stringify(s.const || s.enum.join('|')) + ')')
  if (s.minimum !== undefined) attrs.push('@Min(' + s.minimum + ')')
  return '  ' + attrs.join(' ') + ' ' + type(original) + ' ' + name
}
const text = 'package cn.edu.dental.billing;\nimport com.fasterxml.jackson.annotation.JsonProperty;\nimport jakarta.validation.Valid;\nimport jakarta.validation.constraints.*;\nimport java.time.OffsetDateTime;\nimport java.util.*;\npublic final class BillingModels {\n private BillingModels(){}\n' + names.map(name => (name === 'FinancialReplacement' ? ' @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)\n' : '') + ' public record ' + name + '(\n' + Object.entries(schemas[name].properties).map(([key, value]) => field(key, value, schemas[name].required.includes(key))).join(',\n') + '){}').join('\n') + '\n}\n'
fs.writeFileSync(require('node:path').resolve(__dirname, '../../backend/src/main/java/cn/edu/dental/billing/BillingModels.java'), text)
