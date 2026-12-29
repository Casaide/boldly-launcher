" Boldly's code colours, light and dark (dark is each colour 20% towards
" white, as in Boldly's code view). Everything else keeps the terminal's own.
hi clear
if exists("syntax_on")
  syntax reset
endif
let g:colors_name = "boldly"
let s:dark = &background ==# "dark"
function! s:c(group, light, dark, ...) abort
  exe "hi" a:group "guifg=" . (s:dark ? a:dark : a:light) "guibg=NONE gui=" . (a:0 ? a:1 : "NONE") "cterm=" . (a:0 ? a:1 : "NONE")
endfunction
call s:c("Comment",    "#5A6480", "#B4BDD8", "italic")
call s:c("String",     "#1E9F6F", "#4BB28C")
call s:c("Character",  "#1E9F6F", "#4BB28C")
call s:c("Number",     "#E0603A", "#E68061")
call s:c("Boolean",    "#E0603A", "#E68061")
call s:c("Float",      "#E0603A", "#E68061")
call s:c("Constant",   "#E0603A", "#E68061")
call s:c("Label",      "#7B5CE6", "#957DEB")
call s:c("Identifier", "#C7791E", "#D2944B")
call s:c("Function",   "#1F6CC4", "#4C89D0")
call s:c("Statement",  "#B0527A", "#C07595")
call s:c("Keyword",    "#B0527A", "#C07595")
call s:c("Conditional","#B0527A", "#C07595")
call s:c("Repeat",     "#B0527A", "#C07595")
call s:c("Operator",   "#B0527A", "#C07595")
call s:c("Type",       "#0E9AA7", "#3EAEB9")
call s:c("PreProc",    "#0E9AA7", "#3EAEB9")
call s:c("Special",    "#C7791E", "#D2944B")
call s:c("Title",      "#1F6CC4", "#4C89D0", "bold")
call s:c("NonText",    "#5A6480", "#B4BDD8")
call s:c("EndOfBuffer","#5A6480", "#B4BDD8")
call s:c("LineNr",     "#5A6480", "#B4BDD8")
