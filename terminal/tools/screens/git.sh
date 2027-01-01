# Store picture: a shopping list kept in git. Each line shows as typed, then runs.
p() { printf '\033[32m$\033[0m %s\n' "$*"; eval "$*"; }
clear
cd ~ && rm -rf notes
p 'git init -q notes && cd notes'
p 'echo "Milk, eggs, the good coffee" > shopping.txt'
p 'git add . && git commit -qm "Shopping list"'
p 'git log --stat --oneline'
