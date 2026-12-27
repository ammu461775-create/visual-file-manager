package com.visualfilemanager.data

data class SmaliInstruction(
    val opcode: String,
    val category: String,
    val syntax: String,
    val example: String,
    val description: String
)

object SmaliInstructionsData {
    val items: List<SmaliInstruction> = listOf(
        SmaliInstruction(
            opcode = "const/4",
            category = "Constants",
            syntax = "const/4 vAA, #+B",
            example = "const/4 v0, 0x1",
            description = "4-bit literal value register mein daalta hai (-8 se 7)."
        ),
        SmaliInstruction(
            opcode = "const-string",
            category = "Constants",
            syntax = "const-string vAA, string@BBBB",
            example = "const-string v0, \"Hello\"",
            description = "String reference register mein load karta hai."
        ),
        SmaliInstruction(
            opcode = "invoke-virtual",
            category = "Invoke",
            syntax = "invoke-virtual {vC, vD, ...}, meth@BBBB",
            example = "invoke-virtual {v0}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;",
            description = "Instance/virtual method call karta hai."
        ),
        SmaliInstruction(
            opcode = "invoke-static",
            category = "Invoke",
            syntax = "invoke-static {vC, vD, ...}, meth@BBBB",
            example = "invoke-static {v0, v1}, Landroid/util/Log;->d(Ljava/lang/String;Ljava/lang/String;)I",
            description = "Static method call karta hai."
        ),
        SmaliInstruction(
            opcode = "move-result",
            category = "Move",
            syntax = "move-result vAA",
            example = "move-result v0",
            description = "Pichhle invoke ya filled-new-array ka primitive/int result leta hai."
        ),
        SmaliInstruction(
            opcode = "move-result-object",
            category = "Move",
            syntax = "move-result-object vAA",
            example = "move-result-object v1",
            description = "Pichhle call ka object reference leta hai."
        ),
        SmaliInstruction(
            opcode = "if-eqz",
            category = "Branch",
            syntax = "if-eqz vAA, :cond_X",
            example = "if-eqz v0, :cond_skip",
            description = "Agar register 0 ke barabar ho toh label par jump karta hai."
        ),
        SmaliInstruction(
            opcode = "return-void",
            category = "Return",
            syntax = "return-void",
            example = "return-void",
            description = "Void method se return karta hai."
        )
    )
}
