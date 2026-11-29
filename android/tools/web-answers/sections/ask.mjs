// Answers for finance/ask.js: "Ask your money" (answerQuestion and exampleQuestions).
// Checked by AskAnswersTest.kt.
//
// The website's real ask.js is run over every question of ask-scenarios.mjs, on the demo and on made-up databases,
// and every field of every answer is written down: the status, the intent, the headline, what was understood,
// the rows (label, value, link), the transactions behind the answer, the match count, the link to Activity and
// the note, or, for a question that could not be answered, the message and the suggestions.
//
// Questions about budgets are asked once with every set of budgets (the same sets the budgets section uses);
// every other question is asked once, with no budgets, because budgets cannot change its answer.

import { importWebModule, save } from '../lib.mjs';
import { budgetSets } from '../finance-scenarios.mjs';
import { madeUpInput } from '../made-up-databases.mjs';
import { askDatasets, isBudgetQuestion, questionsFor } from '../ask-scenarios.mjs';

/** One question's answer, with the budgets it was asked with ("" when it was asked with none). */
function askOne(ask, dataset, question, budgetSet) {
  const options = { today: question.today };
  if (budgetSet) options.budgets = budgetSet.budgets;
  return {
    text: question.text,
    today: question.today,
    budgetSet: budgetSet ? budgetSet.name : null,
    result: ask.answerQuestion(question.text, dataset.database, options),
  };
}

export default async function exportAsk() {
  const ask = await importWebModule('finance/ask.js');
  const sets = budgetSets();

  const datasets = [];
  for (const dataset of await askDatasets()) {
    const answers = [];
    for (const question of questionsFor(dataset)) {
      if (isBudgetQuestion(question.text)) {
        for (const set of sets) answers.push(askOne(ask, dataset, question, set));
      } else {
        answers.push(askOne(ask, dataset, question, null));
      }
    }

    // The six examples shown on the Ask page, on the dataset's own day, on its other days, and with no day given.
    const examples = [dataset.today, ...dataset.todays].map((today) => ({ today, questions: ask.exampleQuestions(dataset.database, { today }) }));

    datasets.push({
      name: dataset.name,
      input: dataset.made ? madeUpInput(dataset.made) : null,
      today: dataset.today,
      answers,
      examples,
      examplesWithoutDay: ask.exampleQuestions(dataset.database),
    });
  }

  save('ask.json', {
    budgetSets: sets.map(({ name, budgets }) => ({ name, budgets })),
    datasets,
  });
}
