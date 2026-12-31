package ru.dndshare.preview

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.sylvieshare.ui.ShareTheme
import ru.sylvieshare.ui.ShareTitle

@RunWith(AndroidJUnit4::class)
class FittedTitleTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun longWeaponKeepsTheBonusAndUsesAvailableLines() {
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val title=buildAnnotatedString {
            append("Светоч последнего хранителя серебряных врат")
            withStyle(SpanStyle(color=Color.Magenta)) { append("\u00a0+3") }
        }
        ui.runOnUiThread {
            ui.activity.setContent {
                ShareTheme {
                    Column {
                        for(scale in listOf(1f,1.65f)) CompositionLocalProvider(
                            LocalDensity provides Density(LocalDensity.current.density,scale)
                        ) {
                            ShareTitle(title,Modifier.width(180.dp).testTag("weapon-$scale"),
                                fontSize=18.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold)
                        }
                        ShareTitle(title,Modifier.width(140.dp).testTag("narrow"),
                            fontSize=16.sp,lineHeight=20.sp,fontWeight=FontWeight.Bold)
                        ShareTitle("Рапира",Modifier.width(180.dp).testTag("short"),fontSize=18.sp)
                    }
                }
            }
        }
        fun layout(tag:String):TextLayoutResult {
            val result=mutableListOf<TextLayoutResult>()
            ui.onNodeWithTag(tag).assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(result) }
            return result.single()
        }
        for(scale in listOf(1f,1.65f)){
            val actual=layout("weapon-$scale")
            val size=actual.layoutInput.style.fontSize.value
            check(actual.lineCount>=2 && !actual.hasVisualOverflow)
            check(actual.getLineEnd(actual.lineCount-1)==title.length)
            check(actual.layoutInput.text.spanStyles.last().item.color==Color.Magenta)
            check(size in 9f..18f)
            if(scale==1f)check(actual.lineCount in 2..3 && size>=13.5f) { "lines="+actual.lineCount+" size="+size }
        }
        val narrow=layout("narrow")
        check(!narrow.hasVisualOverflow && narrow.lineCount in 2..3)
        check(narrow.layoutInput.style.fontSize.value>=12f)
        check(narrow.getLineEnd(narrow.lineCount-1)==title.length)
        check(layout("short").lineCount==1)
        check(layout("short").layoutInput.style.fontSize==18.sp)
    }
}
