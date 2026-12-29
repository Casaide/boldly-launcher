" CUE, coloured as Boldly's code view: field names, strings, numbers,
" comments. Routine files are CUE too; in them, a call's verb ("torch.on")
" and $references inside strings get the colours Boldly gives them.
if exists("b:current_syntax")
  finish
endif

syn keyword cueConstant true false null _ _\|_
syn keyword cueType bool string bytes number int float uint
syn keyword cueKeyword package import let if for in
syn match cueNumber "\<-\?\d\+\(\.\d\+\)\?\([eE][+-]\?\d\+\)\?\([KMGTP]i\?\)\?\>"
syn match cueNumber "\<0[xX]\x\+\>"
syn match cueRef "\$[A-Za-z_][A-Za-z0-9_.]*" contained
syn match cueRef "\${[^}]*}" contained
syn region cueString start=+"+ skip=+\\\\\|\\"+ end=+"+ oneline contains=cueRef,cueEscape
syn region cueString start=+"""+ end=+"""+ contains=cueRef,cueEscape
syn match cueEscape "\\." contained
" A verb a routine calls: call: "group.verb".
syn match cueVerb +\(\<call:\s*\)\@<="[A-Za-z_][A-Za-z0-9_]*\.[A-Za-z0-9_.]*"+
syn match cueKey "\<#\?[A-Za-z_$][A-Za-z0-9_$]*[?!]\?\ze\s*:\([^=]\|$\)"
syn match cueKey +"[^"]*"\ze\s*:\([^=]\|$\)+
syn match cueComment "//.*$"

hi def link cueConstant Number
hi def link cueType Type
hi def link cueKeyword Statement
hi def link cueNumber Number
hi def link cueString String
hi def link cueEscape String
hi def link cueRef Identifier
hi def link cueVerb Function
hi def link cueKey Label
hi def link cueComment Comment

let b:current_syntax = "cue"
