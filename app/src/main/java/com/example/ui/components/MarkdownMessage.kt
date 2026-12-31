package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.delay

private sealed interface MarkdownBlock {
    data class TextBlock(val lines: List<String>) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
}

@Composable
fun MarkdownMessageContent(
    markdown: String,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val bodyColor = MaterialTheme.colorScheme.onSurface
    val accentColor = MaterialTheme.colorScheme.primary
    val codeBgColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.CodeBlock -> {
                    CodeSnippetCard(
                        language = block.language,
                        code = block.code,
                    )
                }

                is MarkdownBlock.TextBlock -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        block.lines.forEach { rawLine ->
                            val line = rawLine.trimEnd()
                            when {
                                line.isBlank() -> {
                                    Spacer(modifier = Modifier.height(4.dp))
                                }

                                line.startsWith("### ") -> {
                                    Text(
                                        text = parseInlineMarkdown(line.removePrefix("### "), accentColor, codeBgColor),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = bodyColor,
                                    )
                                }

                                line.startsWith("## ") -> {
                                    Text(
                                        text = parseInlineMarkdown(line.removePrefix("## "), accentColor, codeBgColor),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = bodyColor,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }

                                line.startsWith("# ") -> {
                                    Text(
                                        text = parseInlineMarkdown(line.removePrefix("# "), accentColor, codeBgColor),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = bodyColor,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }

                                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                                    val content = line.trimStart().drop(2)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "•",
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                            color = accentColor,
                                        )
                                        Text(
                                            text = parseInlineMarkdown(content, accentColor, codeBgColor),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = bodyColor,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }

                                NUMBERED_LIST_REGEX.containsMatchIn(line.trimStart()) -> {
                                    val trimmed = line.trimStart()
                                    val match = NUMBERED_LIST_REGEX.find(trimmed)
                                    val prefix = match?.value?.trimEnd().orEmpty()
                                    val content = trimmed.removePrefix(match?.value.orEmpty())
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = prefix,
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = accentColor,
                                        )
                                        Text(
                                            text = parseInlineMarkdown(content, accentColor, codeBgColor),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = bodyColor,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }

                                else -> {
                                    Text(
                                        text = parseInlineMarkdown(line, accentColor, codeBgColor),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = bodyColor,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeSnippetCard(
    language: String,
    code: String,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = language.ifBlank { "code" }.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        letterSpacing = 0.8.sp,
                    ),
                    color = MaterialTheme.colorScheme.primary,
                )
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    },
                    modifier = Modifier.testTag("copy_code_button"),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.code_copy_desc),
                        tint = if (copied) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Text(
                    text = code,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }
        }
    }
}

private val NUMBERED_LIST_REGEX = Regex("^\\d+\\.\\s+")

private fun parseMarkdownBlocks(input: String): List<MarkdownBlock> {
    val lines = input.replace("\r\n", "\n").split("\n")
    val blocks = mutableListOf<MarkdownBlock>()
    val textBuffer = mutableListOf<String>()
    val codeBuffer = mutableListOf<String>()
    var inCode = false
    var currentLang = ""

    fun flushText() {
        if (textBuffer.isNotEmpty()) {
            blocks.add(MarkdownBlock.TextBlock(textBuffer.toList()))
            textBuffer.clear()
        }
    }

    for (line in lines) {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                flushText()
                inCode = true
                currentLang = trimmed.removePrefix("```").trim()
            } else {
                blocks.add(
                    MarkdownBlock.CodeBlock(
                        language = currentLang,
                        code = codeBuffer.joinToString("\n"),
                    ),
                )
                codeBuffer.clear()
                currentLang = ""
                inCode = false
            }
        } else if (inCode) {
            codeBuffer.add(line)
        } else {
            textBuffer.add(line)
        }
    }

    if (inCode && codeBuffer.isNotEmpty()) {
        blocks.add(MarkdownBlock.CodeBlock(currentLang, codeBuffer.joinToString("\n")))
    } else {
        flushText()
    }

    return blocks
}

private fun parseInlineMarkdown(
    text: String,
    accentColor: androidx.compose.ui.graphics.Color,
    codeBgColor: androidx.compose.ui.graphics.Color,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end != -1) {
                    val startLen = length
                    append(text.substring(i + 2, end))
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold), startLen, length)
                    i = end + 2
                } else {
                    append(text[i])
                    i++
                }
            }

            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end != -1) {
                    val startLen = length
                    append(text.substring(i + 1, end))
                    addStyle(
                        SpanStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 13.5.sp,
                            color = accentColor,
                            background = codeBgColor.copy(alpha = 0.7f),
                        ),
                        startLen,
                        length,
                    )
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }

            text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ') -> {
                val end = text.indexOf('*', i + 1)
                if (end != -1 && end > i + 1) {
                    val startLen = length
                    append(text.substring(i + 1, end))
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), startLen, length)
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }

            else -> {
                append(text[i])
                i++
            }
        }
    }
}
